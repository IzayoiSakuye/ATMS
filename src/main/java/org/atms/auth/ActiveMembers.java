package org.atms.auth;

import java.util.List;
import java.util.Optional;

import org.atms.auth.AuthRepository.Role;
import org.atms.auth.AuthService.Session;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/** 提供在队成员的最小投影，并在调用方的事务快照内复核权限。 */
@Component
public class ActiveMembers {
    private static final String MEMBERS = "SELECT id, nickname FROM `user` WHERE status = 'ACTIVE'";
    private static final RowMapper<Member> MEMBER = (row, n) ->
            new Member(row.getLong("id"), row.getString("nickname"));

    private final NamedParameterJdbcTemplate jdbc;

    /** 使用调用方事务所用的数据源。 */
    ActiveMembers(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 按主键查找仍在队的成员。 */
    public Optional<Member> find(long id) {
        return jdbc.query(MEMBERS + " AND id = :id", new MapSqlParameterSource("id", id), MEMBER)
                .stream().findFirst();
    }

    /** 按主键排序列出在队成员。空筛选表示全体。 */
    public List<Member> list(List<Long> ids) {
        if (ids.isEmpty()) {
            return jdbc.query(MEMBERS + " ORDER BY id", MEMBER);
        }
        return jdbc.query(MEMBERS + " AND id IN (:ids) ORDER BY id", new MapSqlParameterSource("ids", ids), MEMBER);
    }

    /** 确认会话对应的成员在当前快照内仍在队。 */
    public void requireActive(Session actor) {
        if (actor == null) {
            throw AuthError.UNAUTHORIZED.failure();
        }
        if (find(actor.userId()).isEmpty()) {
            throw AuthError.ACCOUNT_INACTIVE.failure();
        }
    }

    /** 在同一快照中检查在队状态和当前管理员角色。 */
    public void requireAdministrator(Session actor) {
        if (actor == null) {
            throw AuthError.UNAUTHORIZED.failure();
        }
        Access access = jdbc.query("SELECT role, status FROM `user` WHERE id = :id",
                new MapSqlParameterSource("id", actor.userId()),
                (row, n) -> new Access(Role.valueOf(row.getString("role")), "ACTIVE".equals(row.getString("status"))))
                .stream().findFirst().filter(Access::active).orElseThrow(AuthError.ACCOUNT_INACTIVE::failure);
        if (!access.role().isAdministrator()) {
            throw AuthError.FORBIDDEN.failure();
        }
    }

    /** 分析和排行仅需成员的主键与展示昵称。 */
    public record Member(long id, String nickname) {
        /** 保留 API 使用的字符串形式主键。 */
        public String userId() {
            return Long.toString(id);
        }
    }

    /** 管理员复核使用的当前角色和在队状态。 */
    private record Access(Role role, boolean active) {}
}
