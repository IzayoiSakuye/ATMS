package org.atms.auth;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.atms.auth.AuthRepository.Profile;
import org.atms.auth.AuthRepository.Role;
import org.atms.auth.MemberInput.Search;
import org.atms.auth.MemberInput.Status;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 查询成员公开资料，并更新已在事务中锁定的用户行。 */
@Repository
class MemberRepository {
    private static final String PROFILES = "SELECT " + AuthRepository.PROFILE_COLUMNS + " FROM `user`";

    private final NamedParameterJdbcTemplate jdbc;

    /** 复用应用数据源和 JDBC 事务。 */
    MemberRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 按主键返回公开资料。 */
    Optional<Profile> profile(long id) {
        return jdbc.query(PROFILES + " WHERE id = :id", new MapSqlParameterSource("id", id),
                AuthRepository::readProfile).stream().findFirst();
    }

    /** 在同一列表快照中统计筛选记录总数。 */
    long count(Filter filter) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM `user`" + filter.where(), filter.args(), Long.class);
    }

    /** 按数值用户 ID 升序读取指定页。 */
    List<Profile> page(Filter filter, int pageSize, long offset) {
        filter.args().addValue("limit", pageSize).addValue("offset", offset);
        return jdbc.query(PROFILES + filter.where() + " ORDER BY id LIMIT :limit OFFSET :offset",
                filter.args(), AuthRepository::readProfile);
    }

    /** 统计全队账号总数和各状态数量，空表的各项均为零。 */
    Summary summary() {
        return jdbc.queryForObject("""
                SELECT COUNT(*) AS total,
                       COUNT(CASE WHEN status = 'ACTIVE' THEN 1 END) AS active,
                       COUNT(CASE WHEN status = 'RETIRED' THEN 1 END) AS retired,
                       COUNT(CASE WHEN status = 'DISABLED' THEN 1 END) AS disabled
                FROM `user`
                """, Map.of(), (row, number) -> new Summary(row.getLong("total"), row.getLong("active"),
                row.getLong("retired"), row.getLong("disabled")));
    }

    /** 只更新资料列，调用方已在锁内合并未提交字段。 */
    void updateProfile(long id, String nickname, String email, int grade) {
        jdbc.update("UPDATE `user` SET nickname = :nickname, email = :email, grade = :grade WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("nickname", nickname)
                        .addValue("email", email).addValue("grade", grade));
    }

    /** 更改状态并原子递增该用户的 Token 版本。 */
    void updateStatus(long id, Status status) {
        jdbc.update("UPDATE `user` SET status = :status, token_ver = token_ver + 1 WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("status", status.name()));
    }

    /** 更改角色并原子递增该用户的 Token 版本。 */
    void updateRole(long id, Role role) {
        jdbc.update("UPDATE `user` SET role = :role, token_ver = token_ver + 1 WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("role", role.name()));
    }

    /** 以相同的 SQL 条件和参数计算筛选总数及读取列表。 */
    record Filter(String where, MapSqlParameterSource args) {
        /** 仅加入已提供的查询条件，关键词中的 LIKE 元字符按字面匹配。 */
        static Filter of(Search search) {
            var where = new StringBuilder(" WHERE 1 = 1");
            var args = new MapSqlParameterSource();
            if (search.keyword() != null && !search.keyword().isBlank()) {
                String escaped = search.keyword().replace("!", "!!").replace("%", "!%").replace("_", "!_");
                where.append(" AND (username LIKE :keyword ESCAPE '!' OR nickname LIKE :keyword ESCAPE '!')");
                args.addValue("keyword", "%" + escaped + "%");
            }
            if (search.grade() != null) {
                where.append(" AND grade = :grade");
                args.addValue("grade", search.grade());
            }
            if (search.status() != null) {
                where.append(" AND status = :status");
                args.addValue("status", search.status().name());
            }
            if (search.role() != null) {
                where.append(" AND role = :role");
                args.addValue("role", search.role().name());
            }
            return new Filter(where.toString(), args);
        }
    }

    /** 列表所附的未筛选状态计数。 */
    record Summary(long total, long active, long retired, long disabled) {}
}
