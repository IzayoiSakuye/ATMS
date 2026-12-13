package org.atms.oj;

import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.dayStart;
import static org.atms.oj.OjData.handleKey;
import static org.atms.oj.OjData.now;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.atms.oj.OjAccountRepository.Member;
import org.atms.oj.OjContestProgress.ContestProblems;
import org.atms.oj.OjData.Account;
import org.atms.oj.OjData.Profile;
import org.atms.oj.OjData.RatedContest;
import org.atms.oj.OjData.Submission;
import org.atms.oj.OjData.SyncStatus;
import org.atms.oj.OjData.Verdict;
import org.atms.oj.OjReportData.RefreshRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 编排绑定同步，先在事务外收集，再统一发布本地数据。 */
@Component
class OjSync {
    private static final Logger LOG = LoggerFactory.getLogger(OjSync.class);
    private static final int PAGE_SIZE = 500;
    private static final int OVERLAP = 16;
    private static final int MAX_PAGES = 400;

    private final OjAccountRepository accounts;
    private final OjTrainingRepository training;
    private final OjReportRepository reports;
    private final OjSnapshots snapshots;
    private final OjContestProgress contestProgress;
    private final OjAdapters adapters;
    private final OjLocks locks;
    private final TransactionTemplate transactions;

    /** 使用各自独立的短事务领取任务和发布结果。 */
    OjSync(OjAccountRepository accounts, OjTrainingRepository training, OjReportRepository reports,
           OjSnapshots snapshots, OjContestProgress contestProgress, OjAdapters adapters, OjLocks locks,
           PlatformTransactionManager manager) {
        this.accounts = accounts;
        this.training = training;
        this.reports = reports;
        this.snapshots = snapshots;
        this.contestProgress = contestProgress;
        this.adapters = adapters;
        this.locks = locks;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** 命名锁覆盖整个任务，其他实例可恢复连接已经释放的 RUNNING 行。 */
    void process(long id) {
        locks.runGuarded("account:" + id, 0, ownsLock -> {
            Job job = transactions.execute(transaction -> claim(id, ownsLock));
            if (job != null) {
                collectAndPublish(job, ownsLock);
            }
            return null;
        }, () -> null);
    }

    /** 加行锁重读任务、绑定和成员状态。 */
    private Job claim(long id, BooleanSupplier ownsLock) {
        Account account = accounts.find(id, true).orElse(null);
        if (account == null || account.unboundAt() != null
                || (account.status() != SyncStatus.PENDING && account.status() != SyncStatus.RUNNING)
                || !ownsLock.getAsBoolean()) {
            return null;
        }
        RefreshRequest refresh = reports.pendingRefresh(id).orElse(null);
        if (!activeMember(account, true)) {
            reports.clearRefresh(id, refresh);
            accounts.state(id, SyncStatus.FAILED, now(), "ACCOUNT_INACTIVE", "用户账号不可用");
            return null;
        }
        accounts.state(id, SyncStatus.RUNNING, now(), null, null);
        return new Job(account, refresh);
    }

    /** 在同步失败时记录公开错误，保持明细和已发布覆盖区间原值。 */
    private void collectAndPublish(Job job, BooleanSupplier ownsLock) {
        try {
            Collected result = collect(job);
            transactions.executeWithoutResult(transaction -> publish(job, result, ownsLock));
        } catch (OjError.Failure error) {
            recordFailure(job, ownsLock, error.error.name(), error.error.message);
        } catch (DuplicateKeyException conflict) {
            recordFailure(job, ownsLock, "OJ_ACCOUNT_ALREADY_BOUND", "该外部账号已被其他成员绑定");
        } catch (TransientDataAccessException unavailable) {
            recordFailure(job, ownsLock, "SERVICE_UNAVAILABLE", "服务暂不可用");
        } catch (RuntimeException unexpected) {
            LOG.error("OJ sync for account {} failed with {}", job.account().id(), unexpected.getClass().getSimpleName());
            recordFailure(job, ownsLock, "INTERNAL_ERROR", "内部服务错误");
        }
    }

    /** 同步上游资料，按绑定归属确定回填或增量扫描窗口。 */
    private Collected collect(Job job) {
        Account account = job.account();
        OjAdapter adapter = adapters.get(account.platform());
        Profile profile = adapter.profile(account.profile().handle(), true);
        LocalDateTime from = coverageStart(account, adapter, profile);
        LocalDateTime end = dayStart(businessDate(now()));
        if (account.submissionUntil() != null && end.isBefore(account.submissionUntil())) {
            end = account.submissionUntil();
        }
        LocalDateTime refreshStart = null;
        if (job.refresh() != null) {
            refreshStart = dayStart(job.refresh().date());
            if (from.isAfter(refreshStart) || end.isBefore(dayStart(job.refresh().date().plusDays(1)))) {
                throw OjError.DAILY_COVERAGE_INCOMPLETE.failure();
            }
        }
        List<Submission> submissions = List.of();
        List<RatedContest> ratings = List.of();
        if (from.isBefore(end)) {
            LocalDateTime scanFrom = scanStart(account, from);
            if (refreshStart != null && refreshStart.isBefore(scanFrom)) {
                scanFrom = refreshStart;
            }
            submissions = scan(adapter, profile.handle(), scanFrom, end);
            ratings = adapter.ratingHistory(profile.handle());
            Profile verified = adapter.profile(account.profile().handle(), true);
            if (!handleKey(verified.handle()).equals(handleKey(profile.handle()))) {
                throw OjError.OJ_INVALID_RESPONSE.failure();
            }
            profile = verified;
        }
        RefreshCounts refreshCounts = job.refresh() == null ? null : refreshCounts(job.refresh().date(), submissions);
        return new Collected(profile, from, end, submissions, ratings, refreshCounts,
                contestProgress.collect(ratings, from, end));
    }

    /** 只从本次完整扫描计算目标日期的提交与去重通过题数。 */
    private RefreshCounts refreshCounts(LocalDate date, List<Submission> items) {
        LocalDateTime start = dayStart(date);
        LocalDateTime end = dayStart(date.plusDays(1));
        var solved = new HashSet<String>();
        int submissions = 0;
        for (Submission item : items) {
            if (!item.time().isBefore(start) && item.time().isBefore(end)) {
                submissions++;
                if (item.verdict() == Verdict.ACCEPTED) {
                    if (item.problemId() == null) {
                        throw OjError.DAILY_COVERAGE_INCOMPLETE.failure();
                    }
                    solved.add(item.problemId());
                }
            }
        }
        return new RefreshCounts(submissions, solved.size());
    }

    /** 初次归集之前检查本地绑定历史和 Codeforces 可验证的曾用标识。 */
    private LocalDateTime coverageStart(Account account, OjAdapter adapter, Profile profile) {
        if (account.submissionFrom() != null) {
            return account.submissionFrom();
        }
        if (accounts.hasEarlierBinding(account, profile.handle())
                || adapter.matchesHistoricHandle(profile.handle(), accounts.earlierHandles(account))) {
            return account.createdAt();
        }
        return dayStart(businessDate(account.createdAt()).minusDays(30));
    }

    /** 从已验证边界前保留一个自然日重叠，并复查更早的待评测提交。 */
    private LocalDateTime scanStart(Account account, LocalDateTime from) {
        if (account.submissionUntil() == null) {
            return from;
        }
        LocalDateTime scanFrom = dayStart(businessDate(account.submissionUntil()).minusDays(1));
        LocalDateTime pending = training.earliestPending(account.id());
        if (pending != null && pending.isBefore(scanFrom)) {
            scanFrom = pending;
        }
        return scanFrom.isBefore(from) ? from : scanFrom;
    }

    /** 用相邻页重叠校验接续，扫描不完整时放弃本次发布。 */
    private List<Submission> scan(OjAdapter adapter, String handle, LocalDateTime from, LocalDateTime end) {
        var collected = new ArrayList<Submission>();
        List<Long> overlap = List.of();
        LocalDateTime previousTime = null;
        int offset = 1;
        for (int pageIndex = 0; pageIndex < MAX_PAGES; pageIndex++, offset += PAGE_SIZE - OVERLAP) {
            List<Submission> page = adapter.submissions(handle, offset, PAGE_SIZE);
            if (page.isEmpty() && overlap.isEmpty()) {
                return collected;
            }
            validatePageOrder(page);
            int start = afterOverlap(page, overlap);
            for (Submission item : page.subList(start, page.size())) {
                if (previousTime != null && previousTime.isBefore(item.time())) {
                    throw OjError.OJ_INVALID_RESPONSE.failure();
                }
                previousTime = item.time();
                if (item.time().isBefore(from)) {
                    return collected;
                }
                if (item.time().isBefore(end)) {
                    collected.add(item);
                }
            }
            if (page.size() < PAGE_SIZE) {
                return collected;
            }
            overlap = page.subList(PAGE_SIZE - OVERLAP, PAGE_SIZE).stream().map(Submission::id).toList();
        }
        throw OjError.OJ_INVALID_RESPONSE.failure();
    }

    /** 确认页内排序符合 Codeforces 提交 ID 降序约定。 */
    private void validatePageOrder(List<Submission> page) {
        for (int index = 1; index < page.size(); index++) {
            if (page.get(index - 1).id() <= page.get(index).id()) {
                throw OjError.OJ_INVALID_RESPONSE.failure();
            }
        }
    }

    /** 定位上一页尾部的完整连续重叠，跳过已处理过的提交。 */
    private int afterOverlap(List<Submission> page, List<Long> overlap) {
        if (overlap.isEmpty()) {
            return 0;
        }
        for (int start = 0; start + overlap.size() <= page.size(); start++) {
            if (page.get(start).id() == overlap.getFirst()) {
                for (int i = 0; i < overlap.size(); i++) {
                    if (page.get(start + i).id() != overlap.get(i)) {
                        throw OjError.OJ_INVALID_RESPONSE.failure();
                    }
                }
                return start + overlap.size();
            }
        }
        throw OjError.OJ_INVALID_RESPONSE.failure();
    }

    /** 复核绑定和成员状态后，同事务发布资料、明细、覆盖和日终快照。 */
    private void publish(Job job, Collected result, BooleanSupplier ownsLock) {
        Account before = job.account();
        Account account = accounts.find(before.id(), true).orElse(null);
        if (account == null || account.unboundAt() != null || account.status() != SyncStatus.RUNNING
                || !ownsLock.getAsBoolean()) {
            return;
        }
        if (!activeMember(account, true)) {
            reports.clearRefresh(account.id(), job.refresh());
            accounts.state(account.id(), SyncStatus.FAILED, now(), "ACCOUNT_INACTIVE", "用户账号不可用");
            return;
        }
        if (!OjService.sameIdentifier(before, account)) {
            identifierChanged(job);
            return;
        }
        if (accounts.activeForHandle(account.platform(), result.profile().handle())
                .filter(owner -> owner.id() != account.id()).isPresent()) {
            throw OjError.OJ_ACCOUNT_ALREADY_BOUND.failure();
        }

        LocalDateTime publicationTime = now();
        if (!result.from().isBefore(result.end())) {
            accounts.publish(account.id(), result.profile(), publicationTime, account.lastSubmissionId(),
                    account.submissionFrom(), account.submissionUntil(), account.ratingFrom(), account.ratingUntil());
            return;
        }

        training.upsertSubmissions(account.id(), result.submissions(), publicationTime);
        publishRatedContests(account.id(), result);
        contestProgress.publish(account.id(), result.contestProblems(), result.end());
        boolean ratingComplete = !training.hasUndatedContests(account.id());
        boolean refreshCurrent = job.refresh() != null
                && reports.pendingRefresh(account.id()).filter(job.refresh()::equals).isPresent();
        var selected = snapshots.publish(account.id(), result.from(), result.end(), publicationTime, ratingComplete,
                refreshCurrent ? job.refresh().date() : null);
        if (refreshCurrent) {
            if (selected == null || selected.dailySubmissions() == null) {
                throw OjError.DAILY_COVERAGE_INCOMPLETE.failure();
            }
            reports.publishRefresh(account, result.profile().handle(), job.refresh(), result.refreshCounts().submissions(),
                    result.refreshCounts().solved(), selected.dailyRating(), publicationTime);
        }

        Long latestId = account.lastSubmissionId();
        for (Submission item : result.submissions()) {
            if (latestId == null || item.id() > latestId) {
                latestId = item.id();
            }
        }
        accounts.publish(account.id(), result.profile(), publicationTime, latestId, result.from(), result.end(),
                ratingComplete ? result.from() : account.ratingFrom(),
                ratingComplete ? result.end() : account.ratingUntil());
    }

    /** 保存区间内的 Rated 参赛及可归属时间未知的候选记录。 */
    private void publishRatedContests(long id, Collected result) {
        var inRange = new ArrayList<RatedContest>();
        var outside = new ArrayList<String>();
        var seen = new HashSet<String>();
        for (RatedContest contest : result.ratings()) {
            if (!seen.add(contest.id())) {
                throw OjError.OJ_INVALID_RESPONSE.failure();
            }
            if (contest.start() == null) {
                if (!contest.settledAt().isBefore(result.from())) {
                    inRange.add(contest);
                }
            } else if (!contest.start().isBefore(result.from()) && contest.start().isBefore(result.end())) {
                inRange.add(contest);
            } else {
                outside.add(contest.id());
            }
        }
        training.upsertContests(id, inRange);
        training.removeUnattributed(id, outside);
    }

    /** 确认绑定所属成员仍为 ACTIVE。 */
    private boolean activeMember(Account account, boolean lock) {
        return accounts.member(account.userId(), lock).map(Member::active).orElse(false);
    }

    /** 只为仍持有绑定同步锁的任务清理标记并记录失败。 */
    private void recordFailure(Job job, BooleanSupplier ownsLock, String code, String message) {
        transactions.executeWithoutResult(transaction -> accounts.find(job.account().id(), true)
                .filter(account -> account.unboundAt() == null && account.status() == SyncStatus.RUNNING
                        && ownsLock.getAsBoolean())
                .ifPresent(account -> {
                    if (OjService.sameIdentifier(job.account(), account)) {
                        reports.clearRefresh(account.id(), job.refresh());
                        accounts.state(account.id(), SyncStatus.FAILED, now(), code, message);
                    } else {
                        identifierChanged(job);
                    }
                }));
    }

    /** 标识修正使本次定向刷新失效，普通同步继续按既有流程重新入队。 */
    private void identifierChanged(Job job) {
        long id = job.account().id();
        if (job.refresh() == null) {
            accounts.state(id, SyncStatus.PENDING, now(), null, null);
        } else {
            reports.clearRefresh(id, job.refresh());
            accounts.failRefreshAfterIdentifierChange(id, now());
        }
    }

    /** 工作线程在绑定行锁下领取的任务及其可选刷新资格。 */
    private record Job(Account account, RefreshRequest refresh) {}

    /** 目标日从本次请求取得的已确认计数。 */
    private record RefreshCounts(int submissions, int solved) {}

    /** 隔离事务外取得的完整批次与本地已发布数据。 */
    private record Collected(Profile profile, LocalDateTime from, LocalDateTime end,
                             List<Submission> submissions, List<RatedContest> ratings, RefreshCounts refreshCounts,
                             List<ContestProblems> contestProblems) {}
}
