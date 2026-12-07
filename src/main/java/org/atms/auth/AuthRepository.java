package org.atms.auth;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/** 在基线用户表上读取账号资料并执行认证相关写入。 */
@Repository
class AuthRepository {
    private static final String SELECT_USER = """
            SELECT id, username, nickname, email, grade, team_id, role, status, must_change_password,
                   created_at, updated_at, password_hash, token_ver
            FROM `user`
            """;

    private final JdbcTemplate jdbc;

    /** 复用应用的数据源和事务。 */
    AuthRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 按唯一用户名读取登录所需的账号。 */
    Optional<Account> findByUsername(String username) {
        return jdbc.query(SELECT_USER + " WHERE username = ?", this::readAccount, username)
                .stream().findFirst();
    }

    /** 按主键读取当前账号及 Token 版本。 */
    Optional<Account> findById(long id) {
        return jdbc.query(SELECT_USER + " WHERE id = ?", this::readAccount, id)
                .stream().findFirst();
    }

    /** 在修改事务中读取并锁定账号的当前状态。 */
    Optional<Account> lockById(long id) {
        return jdbc.query(SELECT_USER + " WHERE id = ? FOR UPDATE", this::readAccount, id)
                .stream().findFirst();
    }

    /** 插入启用的队员并返回数据库生成的主键。 */
    long insertMember(String username, String nickname, String email, int grade, String hash) {
        var keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO `user` (username, nickname, email, grade, password_hash, role, status,
                                        must_change_password)
                    VALUES (?, ?, ?, ?, ?, 'MEMBER', 'ACTIVE', FALSE)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, username);
            statement.setString(2, nickname);
            statement.setString(3, email);
            statement.setInt(4, grade);
            statement.setString(5, hash);
            return statement;
        }, keyHolder);
        return Objects.requireNonNull(keyHolder.getKey()).longValue();
    }

    /** 按启用状态和当前版本更新本人密码，同时撤销旧 Token。 */
    int changePassword(long id, int version, String hash) {
        return jdbc.update("""
                UPDATE `user`
                SET password_hash = ?, must_change_password = FALSE, token_ver = token_ver + 1
                WHERE id = ? AND token_ver = ? AND status = 'ACTIVE'
                """, hash, id, version);
    }

    /** 更新已锁定的目标账号并标记其下次登录须改密。 */
    void resetPassword(long id, String hash) {
        jdbc.update("""
                UPDATE `user`
                SET password_hash = ?, must_change_password = TRUE, token_ver = token_ver + 1
                WHERE id = ?
                """, hash, id);
    }

    /** 仅为仍启用且版本匹配的账号撤销 Token。 */
    int revoke(long id, int version) {
        return jdbc.update("""
                UPDATE `user` SET token_ver = token_ver + 1
                WHERE id = ? AND token_ver = ? AND status = 'ACTIVE'
                """, id, version);
    }

    /** 将数据库账号映射为认证内部数据和可公开的资料。 */
    private Account readAccount(ResultSet row, int rowNumber) throws SQLException {
        Long teamId = row.getObject("team_id", Long.class);
        var profile = new Profile(row.getString("id"), row.getString("username"), row.getString("nickname"),
                row.getString("email"), row.getInt("grade"), teamId == null ? null : teamId.toString(),
                Role.valueOf(row.getString("role")), row.getString("status"),
                row.getBoolean("must_change_password"),
                row.getObject("created_at", LocalDateTime.class).atOffset(ZoneOffset.UTC),
                row.getObject("updated_at", LocalDateTime.class).atOffset(ZoneOffset.UTC));
        return new Account(profile, row.getString("password_hash"), row.getInt("token_ver"));
    }

    /** 保存认证所需的数据库账号快照。 */
    record Account(Profile profile, String passwordHash, int tokenVersion) {
        /** 避免框架的诊断输出记录密码或哈希。 */
        @Override
        public String toString() {
            return "Account";
        }
    }

    /** 提供本人资料及注册成功的响应字段。 */
    record Profile(String id, String username, String nickname, String email, int grade, String teamId,
                   Role role, String status, boolean mustChangePassword, OffsetDateTime createdAt,
                   OffsetDateTime updatedAt) {}

    /** 对应用户表的角色值。 */
    enum Role {
        SUPER_ADMIN, ADMIN, MEMBER
    }
}
