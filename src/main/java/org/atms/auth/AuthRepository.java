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
    static final String PROFILE_COLUMNS = """
            id, username, nickname, email, grade, team_id, role, status, must_change_password, created_at, updated_at
            """;
    private static final String SELECT_USER = """
            SELECT %s, password_hash, token_ver
            FROM `user`
            """.formatted(PROFILE_COLUMNS.strip());

    private final JdbcTemplate jdbc;

    /**
     * 复用应用的数据源和事务。
     *
     * @param jdbc 配置为使用应用数据源的模板
     */
    AuthRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 按唯一用户名读取登录所需的账号。
     *
     * @param username 登录时提交的用户名
     * @return 含密码哈希和版本的账号快照，账号不存在时为空
     */
    Optional<Account> findByUsername(String username) {
        return jdbc.query(SELECT_USER + " WHERE username = ?", this::readAccount, username)
                .stream().findFirst();
    }

    /**
     * 按主键读取当前账号及 Token 版本。
     *
     * @param id 账号的数据库主键
     * @return 当前账号快照，账号不存在时为空
     */
    Optional<Account> findById(long id) {
        return jdbc.query(SELECT_USER + " WHERE id = ?", this::readAccount, id)
                .stream().findFirst();
    }

    /**
     * 在调用方的事务中读取账号并持有行锁至事务结束。
     *
     * @param id 待锁定账号的数据库主键
     * @return 加锁查询得到的账号快照，账号不存在时为空
     */
    Optional<Account> lockById(long id) {
        return jdbc.query(SELECT_USER + " WHERE id = ? FOR UPDATE", this::readAccount, id)
                .stream().findFirst();
    }

    /**
     * 按主键顺序锁定操作者和目标，统一成员管理和密码重置的锁顺序。
     *
     * @return 按操作者、目标顺序返回账号，缺失账号保留为空
     */
    LockedAccounts lockAccounts(long actorId, long targetId) {
        Optional<Account> first = lockById(Math.min(actorId, targetId));
        Optional<Account> second = actorId == targetId ? first : lockById(Math.max(actorId, targetId));
        return actorId <= targetId ? new LockedAccounts(first, second) : new LockedAccounts(second, first);
    }

    /**
     * 创建启用账号，由调用方指定角色和首次改密要求。
     *
     * @param username 用于登录的唯一用户名
     * @param nickname 对外显示的昵称
     * @param email 可选邮箱，未填写时为 {@code null}
     * @param grade 入学年份
     * @param hash 初始密码的 BCrypt 哈希
     * @param role 已由调用方校验的账号角色
     * @param mustChangePassword 是否必须在首次登录后改密
     * @return 数据库生成的账号主键
     */
    long insertAccount(String username, String nickname, String email, int grade, String hash,
                       Role role, boolean mustChangePassword) {
        var keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO `user` (username, nickname, email, grade, password_hash, role, status,
                                        must_change_password)
                    VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, username);
            statement.setString(2, nickname);
            statement.setString(3, email);
            statement.setInt(4, grade);
            statement.setString(5, hash);
            statement.setString(6, role.name());
            statement.setBoolean(7, mustChangePassword);
            return statement;
        }, keyHolder);
        return Objects.requireNonNull(keyHolder.getKey()).longValue();
    }

    /**
     * 按启用状态和版本更新密码，清除改密标记并递增撤销版本。
     *
     * @param id 本人账号的数据库主键
     * @param version 已验证 Token 携带的预期账号版本
     * @param hash 新密码的 BCrypt 哈希
     * @return 成功更新时为 1，账号不存在、未启用或版本不匹配时为 0
     */
    int changePassword(long id, int version, String hash) {
        return jdbc.update("""
                UPDATE `user`
                SET password_hash = ?, must_change_password = FALSE, token_ver = token_ver + 1
                WHERE id = ? AND token_ver = ? AND status = 'ACTIVE'
                """, hash, id, version);
    }

    /**
     * 为目标账号设置临时密码和改密标记，并递增版本以撤销旧 Token。
     *
     * @param id 当前事务中已锁定且通过重置权限检查的目标账号主键
     * @param hash 临时密码的 BCrypt 哈希
     */
    void resetPassword(long id, String hash) {
        jdbc.update("""
                UPDATE `user`
                SET password_hash = ?, must_change_password = TRUE, token_ver = token_ver + 1
                WHERE id = ?
                """, hash, id);
    }

    /**
     * 仅为仍启用且版本匹配的账号递增撤销版本。
     *
     * @param id 本人账号的数据库主键
     * @param version 已验证 Token 携带的预期账号版本
     * @return 成功更新时为 1，账号不存在、未启用或版本不匹配时为 0
     */
    int revoke(long id, int version) {
        return jdbc.update("""
                UPDATE `user` SET token_ver = token_ver + 1
                WHERE id = ? AND token_ver = ? AND status = 'ACTIVE'
                """, id, version);
    }

    /**
     * 将数据库账号映射为认证内部数据和本人资料。
     *
     * @param row 已定位到待映射账号的结果集
     * @param rowNumber JDBC 行映射器传入的行号
     * @return 将密码哈希和撤销版本存放于本人资料之外的账号快照
     * @throws SQLException 无法读取结果集中的字段
     */
    private Account readAccount(ResultSet row, int rowNumber) throws SQLException {
        return new Account(readProfile(row, rowNumber), row.getString("password_hash"), row.getInt("token_ver"));
    }

    /** 将用户表的公开字段映射为共享资料响应。 */
    static Profile readProfile(ResultSet row, int rowNumber) throws SQLException {
        Long teamId = row.getObject("team_id", Long.class);
        return new Profile(row.getString("id"), row.getString("username"), row.getString("nickname"),
                row.getString("email"), row.getInt("grade"), teamId == null ? null : teamId.toString(),
                Role.valueOf(row.getString("role")), row.getString("status"),
                row.getBoolean("must_change_password"),
                row.getObject("created_at", LocalDateTime.class).atOffset(ZoneOffset.UTC),
                row.getObject("updated_at", LocalDateTime.class).atOffset(ZoneOffset.UTC));
    }

    /** 保存按身份归位的两个加锁账号。 */
    record LockedAccounts(Optional<Account> actor, Optional<Account> target) {}

    /** 保存认证所需的数据库账号快照。 */
    record Account(Profile profile, String passwordHash, int tokenVersion) {
        /**
         * 避免框架的诊断输出记录密码或哈希。
         *
         * @return 诊断用的类型名
         */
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
        SUPER_ADMIN, ADMIN, MEMBER;

        /** 判断角色是否具有管理员权限。 */
        boolean isAdministrator() {
            return this == ADMIN || this == SUPER_ADMIN;
        }
    }
}
