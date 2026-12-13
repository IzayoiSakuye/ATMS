package org.atms.auth;

import java.util.List;

import org.atms.auth.AuthRepository.Account;
import org.atms.auth.AuthRepository.Profile;
import org.atms.auth.AuthRepository.Role;
import org.atms.auth.AuthService.Session;
import org.atms.auth.MemberInput.Creation;
import org.atms.auth.MemberInput.ProfilePatch;
import org.atms.auth.MemberInput.Search;
import org.atms.auth.MemberInput.Status;
import org.atms.auth.MemberRepository.Filter;
import org.atms.auth.MemberRepository.Summary;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 在成员资料和账号管理的事务边界内执行权限检查。 */
@Service
class MemberService {
    private final AuthService auth;
    private final AuthRepository accounts;
    private final MemberRepository members;

    /** 复用 Auth 账号会话及成员公开资料存取。 */
    MemberService(AuthService auth, AuthRepository accounts, MemberRepository members) {
        this.auth = auth;
        this.accounts = accounts;
        this.members = members;
    }

    /** 使用同一数据库快照读取筛选总数、当前页和全队汇总。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Page list(Session session, Search search) {
        requireAdministrator(session.profile().role());
        Filter filter = Filter.of(search);
        long total = members.count(filter);
        long offset = (search.page() - 1L) * search.pageSize();
        List<Profile> items = offset >= total ? List.of() : members.page(filter, search.pageSize(), offset);
        return new Page(items, search.page(), search.pageSize(), total, Math.ceilDiv(total, search.pageSize()),
                members.summary());
    }

    /** 允许本人和管理员读取账号公开资料。 */
    Profile detail(Session session, long id) {
        requireSelfOrAdmin(session, id);
        return members.profile(id).orElseThrow(AuthError.USER_NOT_FOUND::failure);
    }

    /** 按当前操作者权限创建启用账号，并要求首次登录改密。 */
    @Transactional
    Profile create(Session session, Creation input) {
        Role newRole = MemberInput.assignableRole(input.role());
        requireManageableRole(session.profile().role(), newRole);
        AuthService.validateName(input.username());
        AuthService.validateName(input.nickname());
        AuthService.validateEmailLength(input.email());
        String hash = auth.hashNewPassword(input.password());

        Account actor = accounts.lockById(session.userId()).orElseThrow(AuthError.TOKEN_REVOKED::failure);
        requireManageableRole(auth.requireFullSession(session, actor), newRole);
        String email = "".equals(input.email()) ? null : input.email();
        return auth.createAccount(input.username(), input.nickname(), email, input.grade(), hash, newRole, true);
    }

    /** 在账号锁内以最新资料为基准合并本次提交的字段。 */
    @Transactional
    Profile updateProfile(Session session, long id, ProfilePatch patch) {
        requireSelfOrAdmin(session, id);
        validateProfilePatch(patch);
        var locked = accounts.lockAccounts(session.userId(), id);
        Role actor = auth.requireFullSession(session, locked.actor().orElseThrow(AuthError.TOKEN_REVOKED::failure));
        Profile target = locked.target().orElseThrow(AuthError.USER_NOT_FOUND::failure).profile();
        boolean self = session.userId() == id;
        if (self ? patch.grade != null : !AuthService.canManage(actor, target.role())) {
            throw AuthError.FORBIDDEN.failure();
        }

        String nickname = patch.nickname == null ? target.nickname() : patch.nickname;
        String email = patch.updatesEmail() ? patch.email : target.email();
        int grade = patch.grade == null ? target.grade() : patch.grade;
        try {
            members.updateProfile(id, nickname, email, grade);
        } catch (DuplicateKeyException conflict) {
            throw AuthService.duplicateAccount(conflict);
        }
        return members.profile(id).orElseThrow(AuthError.INTERNAL_ERROR::failure);
    }

    /** 保护本人和唯一超级管理员，只在状态变化时撤销目标会话。 */
    @Transactional
    StatusChange changeStatus(Session session, long id, Status status) {
        requireAdministrator(session.profile().role());
        var locked = accounts.lockAccounts(session.userId(), id);
        Role actor = auth.requireFullSession(session, locked.actor().orElseThrow(AuthError.TOKEN_REVOKED::failure));
        requireAdministrator(actor);
        Profile target = locked.target().orElseThrow(AuthError.USER_NOT_FOUND::failure).profile();
        if (actor == Role.SUPER_ADMIN && target.role() == Role.SUPER_ADMIN) {
            throw AuthError.PROTECTED_SUPER_ADMIN.failure();
        }
        if (session.userId() == id || !AuthService.canManage(actor, target.role())) {
            throw AuthError.FORBIDDEN.failure();
        }

        Status oldStatus = Status.valueOf(target.status());
        if (oldStatus != status) {
            members.updateStatus(id, status);
        }
        return new StatusChange(target.id(), oldStatus, status);
    }

    /** 仅允许超级管理员调整普通管理员和队员的角色。 */
    @Transactional
    RoleChange changeRole(Session session, long id, String newRole) {
        requireSuperAdmin(session.profile().role());
        Role role = MemberInput.assignableRole(newRole);
        var locked = accounts.lockAccounts(session.userId(), id);
        Role actor = auth.requireFullSession(session, locked.actor().orElseThrow(AuthError.TOKEN_REVOKED::failure));
        requireSuperAdmin(actor);
        Profile target = locked.target().orElseThrow(AuthError.USER_NOT_FOUND::failure).profile();
        if (target.role() == Role.SUPER_ADMIN) {
            throw AuthError.PROTECTED_SUPER_ADMIN.failure();
        }

        if (target.role() != role) {
            members.updateRole(id, role);
        }
        return new RoleChange(target.id(), target.role(), role);
    }

    /** 拒绝无字段更新和非法昵称或邮箱。 */
    private void validateProfilePatch(ProfilePatch patch) {
        if (patch.nickname == null && patch.grade == null && !patch.updatesEmail()) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        if (patch.nickname != null) {
            AuthService.validateName(patch.nickname);
        }
        if ("".equals(patch.email)) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        AuthService.validateEmailLength(patch.email);
    }

    /** 在访问目标前拒绝普通队员的跨账号请求。 */
    private void requireSelfOrAdmin(Session session, long id) {
        if (session.userId() != id && !session.isAdministrator()) {
            throw AuthError.FORBIDDEN.failure();
        }
    }

    /** 管理入口要求当前角色为管理员或超级管理员。 */
    private void requireAdministrator(Role role) {
        if (role != Role.ADMIN && role != Role.SUPER_ADMIN) {
            throw AuthError.FORBIDDEN.failure();
        }
    }

    /** 按开户角色层级拒绝越权请求。 */
    private void requireManageableRole(Role actor, Role role) {
        if (!AuthService.canManage(actor, role)) {
            throw AuthError.FORBIDDEN.failure();
        }
    }

    /** 角色调整仅由超级管理员执行。 */
    private void requireSuperAdmin(Role role) {
        if (role != Role.SUPER_ADMIN) {
            throw AuthError.FORBIDDEN.failure();
        }
    }

    /** 成员列表及两种计数口径。 */
    record Page(List<Profile> items, int page, int pageSize, long total, long totalPages, Summary summary) {}

    /** 状态变更结果，重复值时新旧状态相同。 */
    record StatusChange(String userId, Status oldStatus, Status newStatus) {}

    /** 角色变更结果，重复值时新旧角色相同。 */
    record RoleChange(String userId, Role oldRole, Role newRole) {}
}
