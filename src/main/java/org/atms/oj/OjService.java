package org.atms.oj;

import static org.atms.oj.OjData.handleKey;
import static org.atms.oj.OjData.now;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.atms.auth.AuthError;
import org.atms.auth.AuthService.Session;
import org.atms.oj.OjAccountRepository.Member;
import org.atms.oj.OjAccountRepository.Role;
import org.atms.oj.OjData.Account;
import org.atms.oj.OjData.AccountView;
import org.atms.oj.OjData.BatchQueued;
import org.atms.oj.OjData.BindResult;
import org.atms.oj.OjData.Latest;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjData.Profile;
import org.atms.oj.OjData.Queued;
import org.atms.oj.OjData.SyncStatus;
import org.atms.oj.OjData.SyncView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 管理本人及管理员授权、账号绑定、人工入队和本地查询。 */
@Service
class OjService {
    private static final long MANUAL_WINDOW = Duration.ofSeconds(60).toNanos();
    private final OjAccountRepository accounts;
    private final OjTrainingRepository training;
    private final OjReportRepository reports;
    private final OjAdapters adapters;
    private final TransactionTemplate transactions;
    private final Map<Long, Integer> manualRequests = new HashMap<>();
    private long manualWindowStart = System.nanoTime();

    /** 通过短事务控制绑定写入，外部核验始终在事务外。 */
    OjService(OjAccountRepository accounts, OjTrainingRepository training, OjReportRepository reports,
              OjAdapters adapters, PlatformTransactionManager manager) {
        this.accounts = accounts;
        this.training = training;
        this.reports = reports;
        this.adapters = adapters;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** 使用官方 Handle 查重，重复绑定同一账号时返回原记录。 */
    BindResult bind(Session actor, long userId, Platform platform, String requestedIdentifier) {
        Member target = requireAccess(actor, userId, true, false);
        requireActive(target);
        String identifier = OjInput.identifier(requestedIdentifier);
        Account active = accounts.activeForUser(userId, platform).orElse(null);
        if (active != null && sameHandle(active.profile().handle(), identifier)) {
            return new BindResult(active.view(), false);
        }

        OjAdapter adapter = adapters.get(platform);
        Profile profile = adapter.profile(identifier, true);
        if (active != null && !sameHandle(active.profile().handle(), profile.handle())
                && adapter.matchesHistoricHandle(profile.handle(), List.of(active.profile().handle()))) {
            return transactions.execute(transaction -> {
                Account current = writable(actor, active.id(), true);
                if (!sameIdentifier(active, current)) {
                    throw AuthError.INVALID_STATE_TRANSITION.failure();
                }
                return new BindResult(current.view(), false);
            });
        }
        if (active == null) {
            checkHandleOwner(userId, platform, profile.handle());
            if (adapter.matchesHistoricHandle(profile.handle(), accounts.otherActiveHandles(userId, platform))) {
                throw OjError.OJ_ACCOUNT_ALREADY_BOUND.failure();
            }
        }
        try {
            return transactions.execute(transaction -> {
                accounts.lockBindingOwner(userId);
                requireActive(requireAccess(actor, userId, true, true));
                Account existing = checkConflicts(userId, platform, profile.handle());
                if (existing != null) {
                    return new BindResult(existing.view(), false);
                }
                long id = accounts.insert(userId, platform, identifier, profile, now());
                return new BindResult(account(id, false).view(), true);
            });
        } catch (DuplicateKeyException conflict) {
            Account existing = checkConflicts(userId, platform, profile.handle());
            if (existing != null) {
                return new BindResult(existing.view(), false);
            }
            // 失败后的并发解绑可能已经清除了有效行，按被数据库裁决的约束返回冲突。
            throw bindingConflict(conflict);
        }
    }

    /** 仅在调用者有权查看目标成员时读取本地绑定列表。 */
    List<AccountView> list(Session actor, long userId, boolean includeUnbound) {
        requireAccess(actor, userId, false, false);
        return accounts.list(userId, includeUnbound).stream().map(Account::view).toList();
    }

    /** 比较新旧标识的上游解析结果，验证改名后仍属于同一账号。 */
    AccountView patch(Session actor, long id, String requestedIdentifier) {
        Account before = writable(actor, id, false);
        String identifier = OjInput.identifier(requestedIdentifier);
        OjAdapter adapter = adapters.get(before.platform());
        Profile previous;
        try {
            previous = adapter.profile(before.profile().handle(), true);
        } catch (OjError.Failure error) {
            if (error.error == OjError.EXTERNAL_ACCOUNT_NOT_FOUND) {
                throw AuthError.INVALID_STATE_TRANSITION.failure();
            }
            throw error;
        }
        Profile replacement = adapter.profile(identifier, true);
        if (!sameHandle(previous.handle(), replacement.handle())) {
            throw AuthError.INVALID_STATE_TRANSITION.failure();
        }
        checkHandleOwner(before.userId(), before.platform(), replacement.handle());
        if (adapter.matchesHistoricHandle(replacement.handle(), accounts.otherActiveHandles(before.userId(),
                before.platform()))) {
            throw OjError.OJ_ACCOUNT_ALREADY_BOUND.failure();
        }

        try {
            return transactions.execute(transaction -> {
                Account current = writable(actor, id, true);
                if (!sameIdentifier(before, current)) {
                    throw AuthError.INVALID_STATE_TRANSITION.failure();
                }
                checkHandleOwner(current.userId(), current.platform(), replacement.handle());
                var time = now();
                accounts.updateIdentifier(id, identifier, replacement, time);
                if (!sameIdentifier(current, identifier, replacement.handle())) {
                    // 入队与领取也锁定绑定行，标识与刷新资格在同一事务中变更。
                    reports.pendingRefresh(id).ifPresent(request -> {
                        reports.clearRefresh(id, request);
                        accounts.failRefreshAfterIdentifierChange(id, time);
                    });
                }
                return account(id, false).view();
            });
        } catch (DuplicateKeyException conflict) {
            throw OjError.OJ_ACCOUNT_ALREADY_BOUND.failure();
        }
    }

    /** 逻辑解绑，重复请求仍成功。 */
    void unbind(Session actor, long id) {
        transactions.executeWithoutResult(transaction -> {
            Account account = account(id, true);
            requireAccess(actor, account.userId(), true, true);
            accounts.unbind(id, now());
            reports.pendingRefresh(id).ifPresent(request -> reports.clearRefresh(id, request));
        });
    }

    /** 单账号手动同步与每日同步共用持久化任务状态。 */
    Queued queue(Session actor, long id) {
        return transactions.execute(transaction -> {
            writable(actor, id, true);
            limitTriggers(actor.userId());
            if (!accounts.queue(id, null, now())) {
                throw OjError.SYNC_IN_PROGRESS.failure();
            }
            return new Queued(Long.toString(id), SyncStatus.PENDING);
        });
    }

    /** 全队同步遵循普通管理员对其他管理员绑定的操作限制。 */
    BatchQueued queueTeam(Session actor, Platform platform) {
        if (!actor.isAdministrator()) {
            throw AuthError.FORBIDDEN.failure();
        }
        limitTriggers(actor.userId());
        return transactions.execute(transaction -> {
            Member member = accounts.member(actor.userId(), true)
                    .orElseThrow(AuthError.ACCOUNT_INACTIVE::failure);
            requireActive(member);
            if (member.role() == Role.MEMBER) {
                throw AuthError.FORBIDDEN.failure();
            }
            Long limitedAdmin = member.role() == Role.SUPER_ADMIN ? null : actor.userId();
            List<Long> ids = accounts.activeIds(platform, limitedAdmin);
            var time = now();
            int accepted = 0;
            for (long id : ids) {
                if (accounts.queue(id, limitedAdmin, time)) {
                    accepted++;
                }
            }
            return new BatchQueued(accepted, ids.size() - accepted);
        });
    }

    /** 状态查询包括有权访问的解绑历史。 */
    SyncView syncStatus(Session actor, long id) {
        Account account = account(id, false);
        requireAccess(actor, account.userId(), false, false);
        return account.syncView();
    }

    /** 从本地读取当前有效绑定最近已发布的日终快照。 */
    Latest latest(Session actor, long userId, Platform platform) {
        requireAccess(actor, userId, false, false);
        String id = Long.toString(userId);
        return training.latest(userId, platform)
                .map(snapshot -> new Latest(id, List.of(snapshot), snapshot.totalSolved(),
                        snapshot.totalSubmissions(), snapshot.dataComplete()))
                .orElseGet(() -> new Latest(id, List.of(), null, null, false));
    }

    /** 提交同步或修正前校验归属、成员生效状态和绑定生效状态。 */
    private Account writable(Session actor, long id, boolean lock) {
        Account account = account(id, lock);
        Member target = requireAccess(actor, account.userId(), true, lock);
        if (account.unboundAt() != null) {
            throw OjError.ACCOUNT_UNBOUND.failure();
        }
        requireActive(target);
        return account;
    }

    /** 返回本人或管理员可操作的成员，普通管理员仅可修改其他队员的绑定。 */
    private Member requireAccess(Session actor, long userId, boolean write, boolean lock) {
        boolean self = actor.userId() == userId;
        if (!self && !actor.isAdministrator()) {
            throw AuthError.FORBIDDEN.failure();
        }
        Member target = accounts.member(userId, lock).orElseThrow(AuthError.USER_NOT_FOUND::failure);
        if (!self && write) {
            Member operator = accounts.member(actor.userId(), lock)
                    .orElseThrow(AuthError.ACCOUNT_INACTIVE::failure);
            requireActive(operator);
            if (operator.role() != Role.SUPER_ADMIN
                    && (operator.role() != Role.ADMIN || target.role() != Role.MEMBER)) {
                throw AuthError.FORBIDDEN.failure();
            }
        }
        return target;
    }

    /** 拒绝为非正常状态的成员启动外部写入或同步。 */
    private void requireActive(Member member) {
        if (!member.active()) {
            throw AuthError.ACCOUNT_INACTIVE.failure();
        }
    }

    /** 根据当前有效记录区分幂等绑定与两类冲突。 */
    private Account checkConflicts(long userId, Platform platform, String handle) {
        Account active = accounts.activeForUser(userId, platform).orElse(null);
        if (active != null) {
            if (sameHandle(active.profile().handle(), handle)) {
                return active;
            }
            throw OjError.PLATFORM_ALREADY_BOUND.failure();
        }
        checkHandleOwner(userId, platform, handle);
        return null;
    }

    /** 确保当前规范 Handle 未登记在其他成员名下。 */
    private void checkHandleOwner(long userId, Platform platform, String handle) {
        if (accounts.activeForHandle(platform, handle).filter(account -> account.userId() != userId).isPresent()) {
            throw OjError.OJ_ACCOUNT_ALREADY_BOUND.failure();
        }
    }

    /** 按数据库明确报告的唯一键映射并发冲突。 */
    private OjError.Failure bindingConflict(DuplicateKeyException error) {
        String message = error.getMostSpecificCause().getMessage();
        return message != null && message.endsWith("uk_oj_platform_user'")
                ? OjError.PLATFORM_ALREADY_BOUND.failure() : OjError.OJ_ACCOUNT_ALREADY_BOUND.failure();
    }

    /** 查找本地绑定并生成标准的不存在错误。 */
    private Account account(long id, boolean lock) {
        return accounts.find(id, lock).orElseThrow(OjError.OJ_ACCOUNT_NOT_FOUND::failure);
    }

    /** 比较官方 Handle 时只忽略大小写。 */
    private boolean sameHandle(String first, String second) {
        return handleKey(first).equals(handleKey(second));
    }

    /** 检测外部核验期间是否发生了另一项标识修正。 */
    static boolean sameIdentifier(Account before, Account current) {
        return sameIdentifier(before, current.identifier(), current.profile().handle());
    }

    /** 比较保存的输入标识和已核验的官方 Handle。 */
    private static boolean sameIdentifier(Account account, String identifier, String handle) {
        return account.identifier().equals(identifier) && account.profile().handle().equals(handle);
    }

    /** 手动入口采用项目现有的 60 秒固定窗口额度。 */
    synchronized void limitTriggers(long userId) {
        long now = System.nanoTime();
        if (now - manualWindowStart >= MANUAL_WINDOW) {
            manualRequests.clear();
            manualWindowStart = now;
        }
        if (manualRequests.merge(userId, 1, (count, one) -> Math.min(count + one, 101)) > 100) {
            throw AuthError.RATE_LIMITED.failure();
        }
    }
}
