package org.atms.auth;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.atms.auth.AuthRepository.Account;
import org.atms.auth.AuthRepository.Profile;
import org.atms.auth.AuthRepository.Role;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 处理注册、登录和账号凭据的事务边界。 */
@Service
public class AuthService {
    private final AuthRepository users;
    private final AuthTokens tokens;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final String missingAccountHash = passwords.encode(UUID.randomUUID().toString());

    /**
     * 注入账号存取和 Access Token 签发组件。
     *
     * @param users 提供账号查询及事务内写入
     * @param tokens 为通过登录验证的账号签发 Access Token
     */
    AuthService(AuthRepository users, AuthTokens tokens) {
        this.users = users;
        this.tokens = tokens;
    }

    /**
     * 注册启用的队员，默认无需改密。
     *
     * @param username 用于登录的唯一用户名
     * @param nickname 对外显示的昵称
     * @param email 可选邮箱，空字符串按未填写处理
     * @param grade 入学年份
     * @param password 用于计算初始 BCrypt 哈希的密码
     * @return 从数据库读取的新账号资料
     */
    @Transactional
    Profile register(String username, String nickname, String email, int grade, String password) {
        validateName(username);
        validateName(nickname);
        validateNewPassword(password);
        validateEmailLength(email);
        String savedEmail = "".equals(email) ? null : email;
        return createAccount(username, nickname, savedEmail, grade, passwords.encode(password), Role.MEMBER, false);
    }

    /** 保存已验证的账号资料和密码哈希，并返回无凭据的资料。 */
    Profile createAccount(String username, String nickname, String email, int grade, String hash,
                          Role role, boolean mustChangePassword) {
        try {
            long id = users.insertAccount(username, nickname, email, grade, hash, role, mustChangePassword);
            return users.findById(id).orElseThrow(AuthError.INTERNAL_ERROR::failure).profile();
        } catch (DuplicateKeyException ex) {
            throw duplicateAccount(ex);
        }
    }

    /**
     * 校验登录凭据并为启用账号签发 Token。
     *
     * @param username 用于查询登录账号的用户名
     * @param password 用于与 BCrypt 哈希比对的密码
     * @return 含 Access Token、有效期和账号改密状态的登录结果
     */
    AuthTokens.Login login(String username, String password) {
        validateName(username);
        Account user = users.findByUsername(username).orElse(null);
        String hash = user == null ? missingAccountHash : user.passwordHash();
        if (!isBcryptInput(password) || !passwords.matches(password, hash) || user == null) {
            throw AuthError.INVALID_CREDENTIALS.failure();
        }
        requireActive(user);
        return tokens.issue(user);
    }

    /**
     * 核对当前账号的启用状态和 Token 撤销版本。
     *
     * @param identity 从已验证 JWT 提取的账号主键和版本
     * @param missingAccount 当前路由在账号不存在时使用的业务错误
     * @return 当前账号资料，包含鉴权使用的角色和必须改密标记
     */
    Profile authenticate(AuthTokens.Identity identity, AuthError missingAccount) {
        Account user = users.findById(identity.id()).orElseThrow(missingAccount::failure);
        validateSession(user, identity);
        return user.profile();
    }

    /**
     * 核对原密码，按 Token 版本条件更新哈希、清除改密标记并撤销旧 Token。
     *
     * @param session 当前请求的已认证主体，用于确定本人账号和预期版本
     * @param oldPassword 当前密码，首次改密时为当前临时密码
     * @param newPassword 符合密码规则且与原密码不同的新密码
     */
    @Transactional
    void changePassword(Session session, String oldPassword, String newPassword) {
        AuthTokens.Identity identity = session.identity();
        Account user = users.findById(identity.id()).orElseThrow(AuthError.TOKEN_REVOKED::failure);
        validateSession(user, identity);
        if (!isBcryptInput(oldPassword) || !passwords.matches(oldPassword, user.passwordHash())) {
            throw AuthError.OLD_PASSWORD_INCORRECT.failure();
        }
        validateNewPassword(newPassword);
        if (oldPassword.equals(newPassword)) {
            throw AuthError.PASSWORD_UNCHANGED.failure();
        }
        requireWrite(users.changePassword(identity.id(), identity.version(), passwords.encode(newPassword)), identity);
    }

    /**
     * 锁定操作者和目标账号后复核权限，设置临时密码、标记必须改密并撤销目标旧 Token。
     * 普通管理员仅可重置队员，超级管理员可重置普通管理员和队员，禁止重置本人。
     *
     * @param session 当前请求的已认证主体，提供操作者身份及请求鉴权时的资料
     * @param targetId 待重置账号的数据库主键
     * @param tempPassword 用于计算目标账号新哈希的临时密码
     */
    @Transactional
    void resetPassword(Session session, long targetId, String tempPassword) {
        if (session.profile().role() == Role.MEMBER) {
            throw AuthError.FORBIDDEN.failure();
        }
        validateNewPassword(tempPassword);
        String hash = passwords.encode(tempPassword);

        long actorId = session.identity().id();
        var locked = users.lockAccounts(actorId, targetId);
        Role actorRole = requireFullSession(session, locked.actor().orElseThrow(AuthError.TOKEN_REVOKED::failure));
        if (actorRole == Role.MEMBER) {
            throw AuthError.FORBIDDEN.failure();
        }

        Account target = locked.target().orElseThrow(AuthError.USER_NOT_FOUND::failure);
        Role targetRole = target.profile().role();
        if (actorId == targetId || !canManage(actorRole, targetRole)) {
            throw AuthError.FORBIDDEN.failure();
        }
        users.resetPassword(targetId, hash);
    }

    /** 用事务内读到的账号复核完整会话，并返回当前角色。 */
    Role requireFullSession(Session session, Account actor) {
        validateSession(actor, session.identity());
        if (actor.profile().mustChangePassword()) {
            throw AuthError.PASSWORD_CHANGE_REQUIRED.failure();
        }
        return actor.profile().role();
    }

    /** 判断操作者角色是否有权管理目标角色，资源归属由调用方检查。 */
    static boolean canManage(Role actor, Role target) {
        return (actor == Role.ADMIN && target == Role.MEMBER)
                || (actor == Role.SUPER_ADMIN && target != Role.SUPER_ADMIN);
    }

    /**
     * 按当前有效版本递增账号的撤销版本，使该账号各设备的旧 Token 失效。
     *
     * @param session 当前请求的已认证主体，提供本人账号和待核对的 Token 版本
     */
    @Transactional
    void logout(Session session) {
        AuthTokens.Identity identity = session.identity();
        requireWrite(users.revoke(identity.id(), identity.version()), identity);
    }

    /**
     * 在条件写入未命中时锁定并读取最新账号，以区分账号失效、版本失效和写入异常。
     *
     * @param affected 条件更新影响的行数，恰为 1 时表示成功
     * @param identity 写入所用的账号主键和预期版本
     */
    private void requireWrite(int affected, AuthTokens.Identity identity) {
        if (affected == 1) {
            return;
        }
        Account current = users.lockById(identity.id()).orElseThrow(AuthError.TOKEN_REVOKED::failure);
        validateSession(current, identity);
        throw AuthError.INTERNAL_ERROR.failure();
    }

    /**
     * 检查账号状态及 Token 版本是否仍匹配。
     *
     * @param user 从数据库读取的当前账号
     * @param identity 已验证的 JWT 身份，提供待核对版本
     */
    private void validateSession(Account user, AuthTokens.Identity identity) {
        requireActive(user);
        if (user.tokenVersion() != identity.version()) {
            throw AuthError.TOKEN_REVOKED.failure();
        }
    }

    /**
     * 禁用或退队账号不能登录或通过鉴权。
     *
     * @param user 待核对启用状态的账号
     */
    private void requireActive(Account user) {
        if (!"ACTIVE".equals(user.profile().status())) {
            throw AuthError.ACCOUNT_INACTIVE.failure();
        }
    }

    /**
     * 校验名称非空白、可用 UTF-8 表示，且符合数据库字符长度限制。
     *
     * @param value 待验证的用户名或昵称
     */
    static void validateName(String value) {
        if (value.isBlank() || value.codePointCount(0, value.length()) > 64
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw AuthError.INVALID_REQUEST.failure();
        }
    }

    /** 限制邮箱长度，使注册、开户和资料更新符合用户表的约束。 */
    static void validateEmailLength(String value) {
        if (value != null && value.codePointCount(0, value.length()) > 255) {
            throw AuthError.INVALID_REQUEST.failure();
        }
    }

    /** 按 Auth 的密码规则验证并计算 BCrypt 哈希。 */
    String hashNewPassword(String value) {
        validateNewPassword(value);
        return passwords.encode(value);
    }

    /**
     * 新密码沿用基线的最小字符数和 BCrypt 字节限制。
     *
     * @param value 待设置的新密码或临时密码
     */
    private void validateNewPassword(String value) {
        if (value.isBlank() || value.codePointCount(0, value.length()) < 12 || !isBcryptInput(value)) {
            throw AuthError.INVALID_PASSWORD.failure();
        }
    }

    /**
     * 避免 BCrypt 截断或 UTF-8 编码替换密码内容。
     *
     * @param value 待计算哈希或比对的密码
     * @return 密码非空且可完整传入 BCrypt 时为 {@code true}
     */
    private boolean isBcryptInput(String value) {
        return !value.isEmpty() && value.length() <= 72 && value.indexOf('\0') < 0
                && StandardCharsets.UTF_8.newEncoder().canEncode(value)
                && value.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    /**
     * 根据 MySQL 报告的约束确定对应的唯一冲突。
     *
     * @param message 数据库异常消息
     * @param key 迁移脚本中定义的唯一键名
     * @return 消息末尾匹配指定键名时为 {@code true}，允许表名前缀
     */
    private static boolean isUniqueKey(String message, String key) {
        return message != null && (message.endsWith("'" + key + "'") || message.endsWith("." + key + "'"));
    }

    /** 将用户表已知的唯一键冲突映射为公开错误。 */
    static RuntimeException duplicateAccount(DuplicateKeyException conflict) {
        String message = conflict.getMostSpecificCause().getMessage();
        if (isUniqueKey(message, "uk_user_username")) {
            return AuthError.USERNAME_ALREADY_EXISTS.failure();
        }
        if (isUniqueKey(message, "uk_user_email")) {
            return AuthError.EMAIL_ALREADY_EXISTS.failure();
        }
        return conflict;
    }

    /**
     * 携带本次请求已验证的身份和当前资料。
     *
     * @param identity 来自已验证 JWT 的账号主键和版本
     * @param profile 鉴权时从数据库读取的账号资料和角色
     */
    public record Session(AuthTokens.Identity identity, Profile profile) {
        /**
         * 提供已验证的当前用户主键。
         *
         * @return JWT 主体对应的用户 ID
         */
        public long userId() {
            return identity.id();
        }

        /**
         * 使用鉴权时从用户表读取的角色判断权限。
         *
         * @return 当前账号是管理员或超级管理员时为 true
         */
        public boolean isAdministrator() {
            return profile.role() == Role.ADMIN || profile.role() == Role.SUPER_ADMIN;
        }
    }
}
