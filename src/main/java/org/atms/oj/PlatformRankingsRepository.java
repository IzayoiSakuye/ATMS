package org.atms.oj;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.atms.oj.OjData.Platform;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 只读取现有同步流程发布的绑定覆盖、提交和 Rating 历史。 */
@Repository
class PlatformRankingsRepository {
    private final NamedParameterJdbcTemplate jdbc;

    PlatformRankingsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Binding> bindings(Platform platform) {
        return jdbc.query("""
                SELECT a.id, a.user_id, a.unbound_at, a.submission_covered_from, a.submission_covered_until,
                    a.rating_covered_from, a.rating_covered_until
                FROM oj_account a JOIN `user` u ON u.id = a.user_id
                WHERE u.status = 'ACTIVE' AND a.platform = :platform AND a.account_kind = 'VERIFIED'
                """, new MapSqlParameterSource("platform", platform.name()), (row, n) -> new Binding(
                row.getLong("id"), row.getLong("user_id"), row.getObject("unbound_at", LocalDateTime.class),
                row.getObject("submission_covered_from", LocalDateTime.class),
                row.getObject("submission_covered_until", LocalDateTime.class),
                row.getObject("rating_covered_from", LocalDateTime.class),
                row.getObject("rating_covered_until", LocalDateTime.class)));
    }

    /** 以结算时间和开赛时间共同限制截至该时刻可用的已发布 Rating。 */
    Map<Long, Integer> ratingsBefore(List<Long> accountIds, LocalDateTime cutoff) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        var result = new HashMap<Long, Integer>();
        jdbc.query("""
                WITH rating_history AS (
                    SELECT a.id AS account_id, c.new_rating,
                        ROW_NUMBER() OVER (PARTITION BY a.id
                            ORDER BY c.contest_start_at DESC, c.updated_at DESC, c.contest_id DESC) AS rating_order
                    FROM oj_account a JOIN oj_contests c ON c.oj_account_id = a.id
                    WHERE a.id IN (:accountIds) AND c.source = 'AUTO' AND c.participant_type = 'OFFICIAL'
                        AND c.new_rating IS NOT NULL AND c.contest_start_at >= a.rating_covered_from
                        AND c.contest_start_at < :cutoff AND c.updated_at < :cutoff
                        AND NOT EXISTS (
                            SELECT 1 FROM oj_contests unknown_contest
                            WHERE unknown_contest.oj_account_id = a.id AND unknown_contest.source = 'AUTO'
                                AND unknown_contest.new_rating IS NOT NULL AND unknown_contest.contest_start_at IS NULL
                                AND (unknown_contest.updated_at IS NULL OR unknown_contest.updated_at < :cutoff)
                        )
                )
                SELECT account_id, new_rating FROM rating_history WHERE rating_order = 1
                """, new MapSqlParameterSource("accountIds", accountIds).addValue("cutoff", cutoff),
                (RowCallbackHandler) row -> result.put(row.getLong("account_id"), row.getInt("new_rating")));
        return result;
    }

    /** 跨有效绑定按成员和题目 ID 聚合，标记仍可能改变精确计数的提交。 */
    Map<Long, SolvedCount> solved(Platform platform, Collection<Long> userIds, LocalDateTime start, LocalDateTime end) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        var result = new HashMap<Long, SolvedCount>();
        jdbc.query("""
                WITH submissions AS (
                    SELECT a.user_id, CASE WHEN TRIM(s.problem_id) = '' THEN NULL ELSE s.problem_id END AS problem_id,
                        s.verdict
                    FROM oj_account a JOIN oj_submission s ON s.oj_account_id = a.id
                    WHERE a.user_id IN (:userIds) AND a.platform = :platform AND a.account_kind = 'VERIFIED'
                        AND s.submitted_at >= :start AND s.submitted_at < :end
                        AND s.submitted_at >= a.submission_covered_from AND s.submitted_at < a.submission_covered_until
                        AND (a.unbound_at IS NULL OR s.submitted_at < a.unbound_at)
                        AND s.verdict IN ('ACCEPTED', 'PENDING', 'UNKNOWN')
                ), problems AS (
                    SELECT user_id, problem_id, MAX(verdict = 'ACCEPTED') AS accepted
                    FROM submissions GROUP BY user_id, problem_id
                )
                SELECT user_id, SUM(problem_id IS NOT NULL AND accepted) AS solved,
                    MAX(problem_id IS NULL OR NOT accepted) AS uncertain
                FROM problems GROUP BY user_id
                """, new MapSqlParameterSource("platform", platform.name()).addValue("userIds", userIds)
                        .addValue("start", start).addValue("end", end),
                (RowCallbackHandler) row -> result.put(row.getLong("user_id"),
                        new SolvedCount(row.getLong("solved"), row.getBoolean("uncertain"))));
        return result;
    }

    record Binding(long id, long userId, LocalDateTime unboundAt, LocalDateTime submissionFrom,
                   LocalDateTime submissionUntil, LocalDateTime ratingFrom, LocalDateTime ratingUntil) {
        boolean coversRatingBefore(LocalDateTime cutoff) {
            return ratingFrom != null && ratingFrom.isBefore(cutoff)
                    && ratingUntil != null && !ratingUntil.isBefore(cutoff)
                    && (unboundAt == null || !unboundAt.isBefore(cutoff));
        }
    }

    record SolvedCount(long count, boolean uncertain) {
        static final SolvedCount EMPTY = new SolvedCount(0, false);
    }
}
