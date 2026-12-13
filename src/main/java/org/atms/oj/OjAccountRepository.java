package org.atms.oj;

import static org.atms.oj.OjData.handleKey;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.atms.auth.AuthError;
import org.atms.oj.OjData.Account;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjData.Profile;
import org.atms.oj.OjData.SyncStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/** 查写绑定、任务状态和随数据一起发布的覆盖边界。 */
@Repository
class OjAccountRepository {
    private static final String ACCOUNTS = "SELECT a.* FROM oj_account a ";
    private final JdbcTemplate jdbc;

    /** 复用应用的 JDBC 和事务连接。 */
    OjAccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 读取权限检查所需的当前角色和成员状态。 */
    Optional<Member> member(long id, boolean lock) {
        return jdbc.query("SELECT role, status FROM `user` WHERE id = ?" + (lock ? " FOR SHARE" : ""),
                (rs, row) -> new Member(Role.valueOf(rs.getString("role")), "ACTIVE".equals(rs.getString("status"))),
                id).stream().findFirst();
    }

    /** 与填报选账号前取得的成员共享锁互斥，避免并发绑定和写入旧手填账号。 */
    void lockBindingOwner(long userId) {
        jdbc.queryForList("SELECT id FROM `user` WHERE id = ? FOR UPDATE", Long.class, userId);
    }

    /** 按内部 ID 查找现有绑定，必要时在写入事务内加行锁。 */
    Optional<Account> find(long id, boolean lock) {
        return jdbc.query(ACCOUNTS + "WHERE a.id = ? AND a.account_kind = 'VERIFIED'"
                + (lock ? " FOR UPDATE" : ""), this::account, id).stream().findFirst();
    }

    /** 读取成员拥有的有效账号。 */
    Optional<Account> activeForUser(long userId, Platform platform) {
        return jdbc.query(ACCOUNTS + "WHERE a.platform = ? AND a.active_user_id = ?", this::account,
                platform.name(), userId).stream().findFirst();
    }

    /** 以与数据库唯一键一致的规则查找 Handle。 */
    Optional<Account> activeForHandle(Platform platform, String handle) {
        return jdbc.query(ACCOUNTS + "WHERE a.platform = ? AND a.active_handle_key = ?", this::account,
                platform.name(), handleKey(handle)).stream().findFirst();
    }

    /** 读取其他成员仍有效的 Handle，用于确认上游改名造成的冲突。 */
    List<String> otherActiveHandles(long userId, Platform platform) {
        return jdbc.queryForList("""
                SELECT oj_username FROM oj_account
                WHERE platform = ? AND active_handle_key IS NOT NULL AND user_id <> ?
                ORDER BY id
                """, String.class, platform.name(), userId);
    }

    /** 按绑定时间和 ID 倒序返回可见绑定。 */
    List<Account> list(long userId, boolean includeUnbound) {
        return jdbc.query(ACCOUNTS + "WHERE a.user_id = ? AND a.account_kind = 'VERIFIED' "
                + (includeUnbound ? "" : "AND a.unbound_at IS NULL ") + "ORDER BY a.created_at DESC, a.id DESC",
                this::account, userId);
    }

    /** 由数据库唯一键裁决并发冲突，创建时即记录待执行状态。 */
    long insert(long userId, Platform platform, String identifier, Profile profile, LocalDateTime time) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var sql = connection.prepareStatement("""
                    INSERT INTO oj_account
                        (user_id, platform, identifier, oj_username, oj_user_id, current_rating, max_rating,
                         rating_title, created_at, updated_at, sync_status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')
                    """, new String[]{"id"});
            sql.setLong(1, userId);
            sql.setString(2, platform.name());
            sql.setString(3, identifier);
            sql.setString(4, profile.handle());
            sql.setString(5, profile.externalId());
            sql.setObject(6, profile.rating());
            sql.setObject(7, profile.maxRating());
            sql.setString(8, profile.title());
            sql.setObject(9, time);
            sql.setObject(10, time);
            return sql;
        }, keys);
        Number id = keys.getKey();
        if (id == null) {
            throw AuthError.INTERNAL_ERROR.failure();
        }
        return id.longValue();
    }

    /** 保留绑定 ID 和训练历史，更新已经核验的账号资料。 */
    void updateIdentifier(long id, String identifier, Profile profile, LocalDateTime time) {
        jdbc.update("""
                UPDATE oj_account
                SET identifier = ?, oj_username = ?, oj_user_id = ?, current_rating = ?, max_rating = ?,
                    rating_title = ?, updated_at = ?
                WHERE id = ?
                """, identifier, profile.handle(), profile.externalId(), profile.rating(), profile.maxRating(),
                profile.title(), time, id);
    }

    /** 仅记录解绑时间，已发布训练数据继续归原绑定。 */
    void unbind(long id, LocalDateTime time) {
        jdbc.update("""
                UPDATE oj_account
                SET unbound_at = ?, updated_at = ?,
                    last_error_code = IF(sync_status IN ('PENDING', 'RUNNING'), 'ACCOUNT_UNBOUND', last_error_code),
                    last_error_message = IF(sync_status IN ('PENDING', 'RUNNING'), '该账号已解绑', last_error_message),
                    sync_status = IF(sync_status IN ('PENDING', 'RUNNING'), 'FAILED', sync_status)
                WHERE id = ? AND unbound_at IS NULL
                """, time, time, id);
    }

    /** 判断成员或已知 Handle 在本次绑定以前是否出现过。 */
    boolean hasEarlierBinding(Account account, String officialHandle) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM oj_account
                    WHERE platform = ? AND account_kind = 'VERIFIED' AND id < ? AND (
                        user_id = ?
                        OR LOWER(oj_username) COLLATE utf8mb4_bin IN (?, ?, ?)
                        OR LOWER(identifier) COLLATE utf8mb4_bin IN (?, ?, ?)
                    ))
                """, Boolean.class, account.platform().name(), account.id(), account.userId(),
                handleKey(account.profile().handle()), handleKey(account.identifier()), handleKey(officialHandle),
                handleKey(account.profile().handle()), handleKey(account.identifier()), handleKey(officialHandle)));
    }

    /** 读取同平台更早解绑的已知 Handle，用于首次归属判断时核对改名。 */
    List<String> earlierHandles(Account account) {
        return jdbc.queryForList("""
                SELECT DISTINCT oj_username COLLATE utf8mb4_bin FROM oj_account
                WHERE platform = ? AND account_kind = 'VERIFIED' AND id < ? AND unbound_at IS NOT NULL
                """, String.class, account.platform().name(), account.id());
    }

    /** 查询全队入队的候选账号，普通管理员可触发自己的绑定和队员绑定。 */
    List<Long> activeIds(Platform platform, Long limitedAdmin) {
        return jdbc.queryForList("""
                SELECT a.id FROM oj_account a JOIN `user` u ON u.id = a.user_id
                WHERE a.platform = ? AND a.active_user_id IS NOT NULL AND u.status = 'ACTIVE'
                  AND (? IS NULL OR u.role = 'MEMBER' OR u.id = ?)
                ORDER BY a.id
                """, Long.class, platform.name(), limitedAdmin, limitedAdmin);
    }

    /** 仅入队仍符合可操作范围的有效绑定，数据库条件保证状态转换原子性。 */
    boolean queue(long id, Long limitedAdmin, LocalDateTime time) {
        return jdbc.update("""
                UPDATE oj_account a JOIN `user` u ON u.id = a.user_id
                SET a.sync_status = 'PENDING', a.updated_at = ?, a.last_error_code = NULL, a.last_error_message = NULL
                WHERE a.id = ? AND a.active_user_id IS NOT NULL AND u.status = 'ACTIVE'
                  AND (? IS NULL OR u.role = 'MEMBER' OR u.id = ?)
                  AND a.sync_status IN ('SUCCESS', 'FAILED')
                """, time, id, limitedAdmin, limitedAdmin) == 1;
    }

    /** 每日只为尚未覆盖上一日的有效绑定入队。 */
    void queueDaily(Platform platform, LocalDateTime time, LocalDateTime cutoff) {
        jdbc.update("""
                UPDATE oj_account a JOIN `user` u ON u.id = a.user_id
                SET a.sync_status = 'PENDING', a.updated_at = ?, a.last_error_code = NULL, a.last_error_message = NULL
                WHERE a.platform = ? AND a.active_user_id IS NOT NULL AND u.status = 'ACTIVE'
                  AND a.sync_status IN ('SUCCESS', 'FAILED')
                  AND (a.submission_covered_until IS NULL OR a.submission_covered_until < ?)
                """, time, platform.name(), cutoff);
    }

    /** 查询最早待执行或待恢复的账号，每轮只交给工作线程有限候选。 */
    List<Long> candidates() {
        return jdbc.queryForList("""
                SELECT id FROM oj_account
                WHERE active_user_id IS NOT NULL AND sync_status IN ('PENDING', 'RUNNING')
                ORDER BY updated_at, id LIMIT 32
                """, Long.class);
    }

    /** 修改任务状态并更新记录时间，保留上次已发布的数据。 */
    void state(long id, SyncStatus status, LocalDateTime time, String code, String message) {
        jdbc.update("""
                UPDATE oj_account SET sync_status = ?, updated_at = ?, last_error_code = ?, last_error_message = ?
                WHERE id = ? AND unbound_at IS NULL
                """, status.name(), time, code, message, id);
    }

    /** 结束因绑定标识变更失效的定向刷新，供成员查询同步状态。 */
    void failRefreshAfterIdentifierChange(long id, LocalDateTime time) {
        state(id, SyncStatus.FAILED, time, AuthError.INVALID_STATE_TRANSITION.name(), "同步期间绑定标识已改变");
    }

    /** 与提交、Rated 比赛和快照在同一事务发布账号资料和覆盖边界。 */
    void publish(long id, Profile profile, LocalDateTime time, Long lastSubmissionId,
                 LocalDateTime submissionFrom, LocalDateTime submissionUntil,
                 LocalDateTime ratingFrom, LocalDateTime ratingUntil) {
        jdbc.update("""
                UPDATE oj_account
                SET oj_username = ?, oj_user_id = ?, current_rating = ?, max_rating = ?, rating_title = ?,
                    last_submission_id = ?, submission_covered_from = ?, submission_covered_until = ?,
                    rating_covered_from = ?, rating_covered_until = ?, history_complete = ?,
                    sync_status = 'SUCCESS', updated_at = ?, last_error_code = NULL, last_error_message = NULL
                WHERE id = ?
                """, profile.handle(), profile.externalId(), profile.rating(), profile.maxRating(), profile.title(),
                lastSubmissionId, submissionFrom, submissionUntil, ratingFrom, ratingUntil, submissionFrom != null,
                time, id);
    }

    /** 从 JDBC 行恢复可空 Rating 和时间边界。 */
    private Account account(ResultSet row, int rowNumber) throws SQLException {
        var profile = new Profile(row.getString("oj_username"), row.getString("oj_user_id"),
                row.getObject("current_rating", Integer.class), row.getObject("max_rating", Integer.class),
                row.getString("rating_title"));
        return new Account(row.getLong("id"), row.getLong("user_id"), Platform.valueOf(row.getString("platform")),
                row.getString("identifier"), profile, row.getObject("created_at", LocalDateTime.class),
                row.getObject("updated_at", LocalDateTime.class), row.getObject("unbound_at", LocalDateTime.class),
                row.getObject("last_submission_id", Long.class), SyncStatus.valueOf(row.getString("sync_status")),
                row.getBoolean("history_complete"), row.getObject("submission_covered_from", LocalDateTime.class),
                row.getObject("submission_covered_until", LocalDateTime.class),
                row.getObject("rating_covered_from", LocalDateTime.class),
                row.getObject("rating_covered_until", LocalDateTime.class),
                row.getString("last_error_code"), row.getString("last_error_message"));
    }

    /** 权限判断所需的成员资料。 */
    record Member(Role role, boolean active) {}

    /** 与现有用户表角色一致。 */
    enum Role { MEMBER, ADMIN, SUPER_ADMIN }
}
