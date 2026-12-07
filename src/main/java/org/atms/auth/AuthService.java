package org.atms.auth;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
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
class AuthService {
    private final AuthRepository users;
    private final AuthTokens tokens;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final String missingAccountHash = passwords.encode(UUID.randomUUID().toString());

    /** 注入账号存取和 Access Token 签发组件。 */
    AuthService(AuthRepository users, AuthTokens tokens) {
        this.users = users;
        this.tokens = tokens;
    }

    /** 注册启用的队员并返回已持久化的本人资料。 */
    @Transactional
    Profile register(String username, String nickname, String email, int grade, String password) {
        validateName(username);
        validateName(nickname);
        validateNewPassword(password);
        if (email != null && email.codePointCount(0, email.length()) > 255) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        String savedEmail = "".equals(email) ? null : email;
        try {
            long id = users.insertMember(username, nickname, savedEmail, grade, passwords.encode(password));
            return users.findById(id).orElseThrow(AuthError.INTERNAL_ERROR::failure).profile();
        } catch (DuplicateKeyException ex) {
            // MySQL may prefix the named constraint with the table name.
            String message = ex.getMostSpecificCause().getMessage();
            if (isUniqueKey(message, "uk_user_username")) {
                throw AuthError.USERNAME_ALREADY_EXISTS.failure();
            }
            if (isUniqueKey(message, "uk_user_email")) {
                throw AuthError.EMAIL_ALREADY_EXISTS.failure();
            }
            throw ex;
        }
    }

    /** 校验登录凭据并为启用账号签发 Token。 */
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

    /** 按已验签身份读取当前资料并验证数据库版本。 */
    Profile authenticate(AuthTokens.Identity identity, AuthError missingAccount) {
        Account user = users.findById(identity.id()).orElseThrow(missingAccount::failure);
        validateSession(user, identity);
        return user.profile();
    }

    /** 核对原密码，以当前 Token 版本提交新密码和撤销操作。 */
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

    /** 重新核对管理员与目标账号，设置临时密码并撤销目标旧 Token。 */
    @Transactional
    void resetPassword(Session session, long targetId, String tempPassword) {
        if (session.profile().role() == Role.MEMBER) {
            throw AuthError.FORBIDDEN.failure();
        }
        validateNewPassword(tempPassword);
        String hash = passwords.encode(tempPassword);

        long actorId = session.identity().id();
        // Lock both accounts in primary-key order before deciding whether the write is allowed.
        Optional<Account> first = users.lockById(Math.min(actorId, targetId));
        Optional<Account> second = actorId == targetId ? first : users.lockById(Math.max(actorId, targetId));
        Account actor = (actorId <= targetId ? first : second).orElseThrow(AuthError.TOKEN_REVOKED::failure);
        validateSession(actor, session.identity());
        if (actor.profile().mustChangePassword()) {
            throw AuthError.PASSWORD_CHANGE_REQUIRED.failure();
        }
        Role actorRole = actor.profile().role();
        if (actorRole == Role.MEMBER) {
            throw AuthError.FORBIDDEN.failure();
        }

        Account target = (actorId <= targetId ? second : first).orElseThrow(AuthError.USER_NOT_FOUND::failure);
        Role targetRole = target.profile().role();
        if (targetRole == Role.SUPER_ADMIN) {
            throw AuthError.PROTECTED_SUPER_ADMIN.failure();
        }
        if (actorId == targetId || (actorRole == Role.ADMIN && targetRole != Role.MEMBER)) {
            throw AuthError.FORBIDDEN.failure();
        }
        users.resetPassword(targetId, hash);
    }

    /** 仅撤销当前有效版本，拒绝已撤销的 Token 再次写入。 */
    @Transactional
    void logout(Session session) {
        AuthTokens.Identity identity = session.identity();
        requireWrite(users.revoke(identity.id(), identity.version()), identity);
    }

    /** 在条件写入未命中时读取最新账号并区分拒绝原因。 */
    private void requireWrite(int affected, AuthTokens.Identity identity) {
        if (affected == 1) {
            return;
        }
        Account current = users.lockById(identity.id()).orElseThrow(AuthError.TOKEN_REVOKED::failure);
        validateSession(current, identity);
        throw AuthError.INTERNAL_ERROR.failure();
    }

    /** 检查账号状态及 Token 版本是否仍匹配。 */
    private void validateSession(Account user, AuthTokens.Identity identity) {
        requireActive(user);
        if (user.tokenVersion() != identity.version()) {
            throw AuthError.TOKEN_REVOKED.failure();
        }
    }

    /** 禁用或退队账号不能登录或通过鉴权。 */
    private void requireActive(Account user) {
        if (!"ACTIVE".equals(user.profile().status())) {
            throw AuthError.ACCOUNT_INACTIVE.failure();
        }
    }

    /** 用户名和昵称使用数据库字符长度限制。 */
    private void validateName(String value) {
        if (value.isBlank() || value.codePointCount(0, value.length()) > 64
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw AuthError.INVALID_REQUEST.failure();
        }
    }

    /** 新密码沿用基线的最小字符数和 BCrypt 字节限制。 */
    private void validateNewPassword(String value) {
        if (value.isBlank() || value.codePointCount(0, value.length()) < 12 || !isBcryptInput(value)) {
            throw AuthError.INVALID_PASSWORD.failure();
        }
    }

    /** 避免 BCrypt 截断或 UTF-8 编码替换密码内容。 */
    private boolean isBcryptInput(String value) {
        return !value.isEmpty() && value.length() <= 72 && value.indexOf('\0') < 0
                && StandardCharsets.UTF_8.newEncoder().canEncode(value)
                && value.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    /** 根据 MySQL 报告的约束确定对应的唯一冲突。 */
    private boolean isUniqueKey(String message, String key) {
        return message != null && (message.endsWith("'" + key + "'") || message.endsWith("." + key + "'"));
    }

    /** 携带本次请求已验证的身份和当前资料。 */
    record Session(AuthTokens.Identity identity, Profile profile) {}
}
