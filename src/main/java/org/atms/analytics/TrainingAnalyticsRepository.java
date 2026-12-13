package org.atms.analytics;

import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.dayStart;
import static org.atms.oj.OjData.instant;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.atms.analytics.TrainingAnalyticsData.ContestRow;
import org.atms.analytics.TrainingAnalyticsData.RatingObservation;
import org.atms.oj.OjData.ParticipantType;
import org.atms.oj.OjData.Platform;
import org.atms.oj.TrainingDateRange;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 读取本地已发布的比赛和 Rating 数据。 */
@Repository
class TrainingAnalyticsRepository {
    private final NamedParameterJdbcTemplate jdbc;

    /** 使用训练分析事务的数据源。 */
    TrainingAnalyticsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 读取该成员已发生的手填和已确认覆盖的自动比赛。 */
    List<ContestRow> contests(long userId, LocalDate today, LocalDateTime now) {
        return jdbc.query("""
                SELECT a.id AS account_id, a.platform, c.contest_id, c.contest_name, c.contest_date,
                    c.contest_start_at, c.participant_type, c.contest_url, c.solved_count, c.total_problems, c.upsolved_count,
                    c.contest_rank, c.old_rating, c.new_rating, c.source, a.submission_covered_until
                FROM oj_account a JOIN oj_contests c ON c.oj_account_id = a.id
                WHERE a.user_id = :id AND (c.contest_start_at IS NULL OR c.contest_start_at <= :now) AND (
                    (c.source = 'MANUAL' AND c.contest_date <= :today)
                    OR (c.source = 'AUTO' AND a.account_kind = 'VERIFIED'
                        AND c.contest_start_at >= a.submission_covered_from
                        AND c.contest_start_at < a.submission_covered_until
                        AND (a.unbound_at IS NULL OR c.contest_start_at < a.unbound_at)))
                ORDER BY c.id DESC
                """, new MapSqlParameterSource("id", userId).addValue("today", today).addValue("now", now),
                (row, n) -> {
                    boolean automatic = "AUTO".equals(row.getString("source"));
                    LocalDateTime startsAt = row.getObject("contest_start_at", LocalDateTime.class);
                    LocalDate date = automatic ? businessDate(startsAt) : row.getObject("contest_date", LocalDate.class);
                    return new ContestRow(row.getLong("account_id"), Platform.valueOf(row.getString("platform")),
                            row.getString("contest_id"), row.getString("contest_name"), date, startsAt,
                            ParticipantType.valueOf(row.getString("participant_type")),
                            row.getString("contest_url"), row.getObject("solved_count", Integer.class),
                            row.getObject("total_problems", Integer.class), row.getObject("upsolved_count", Integer.class),
                            row.getObject("contest_rank", Integer.class), row.getObject("old_rating", Integer.class),
                            row.getObject("new_rating", Integer.class),
                            automatic ? instant(row.getObject("submission_covered_until", LocalDateTime.class)) : null,
                            automatic);
                });
    }

    /** 按平台读取区间内观测及可用于基准的历史 Rating。 */
    List<RatingObservation> ratings(List<Long> ids, Platform platform, TrainingDateRange range) {
        if (ids.isEmpty()) {
            return List.of();
        }
        var params = new MapSqlParameterSource("ids", ids).addValue("platform", platform.name());
        if (platform == Platform.CODEFORCES) {
            return automaticRatings(params, range);
        }
        return manualRatings(params, range);
    }

    /** 读取确认覆盖内的 CF Rated 比赛记录。 */
    private List<RatingObservation> automaticRatings(MapSqlParameterSource params, TrainingDateRange range) {
        params.addValue("start", dayStart(range.startDate())).addValue("end", dayStart(range.endDate()));
        return jdbc.query("""
                SELECT a.user_id, a.id AS account_id, c.contest_start_at, c.new_rating AS rating,
                    (a.rating_covered_from <= :start AND a.rating_covered_until >= :start
                        AND (a.unbound_at IS NULL OR a.unbound_at >= :start)) AS baseline_eligible
                FROM oj_account a JOIN oj_contests c ON c.oj_account_id = a.id
                WHERE a.user_id IN (:ids) AND a.platform = :platform AND a.account_kind = 'VERIFIED'
                    AND c.source = 'AUTO' AND c.new_rating IS NOT NULL AND c.updated_at IS NOT NULL
                    AND c.contest_start_at >= a.rating_covered_from AND c.contest_start_at < a.rating_covered_until
                    AND c.contest_start_at < :end AND (a.unbound_at IS NULL OR c.contest_start_at < a.unbound_at)
                ORDER BY c.contest_start_at DESC, c.updated_at DESC, c.id DESC
                """, params, (row, n) -> new RatingObservation(row.getLong("user_id"), row.getLong("account_id"),
                businessDate(row.getObject("contest_start_at", LocalDateTime.class)), row.getInt("rating"),
                row.getBoolean("baseline_eligible")));
    }

    /** 读取其他平台明确填写的日报 Rating。 */
    private List<RatingObservation> manualRatings(MapSqlParameterSource params, TrainingDateRange range) {
        params.addValue("end", range.endDate());
        return jdbc.query("""
                SELECT a.user_id, a.id AS account_id, s.statistic_date, s.daily_rating AS rating
                FROM oj_account a JOIN oj_statistic s ON s.oj_account_id = a.id
                WHERE a.user_id IN (:ids) AND a.platform = :platform
                    AND s.daily_source = 'MANUAL' AND s.daily_rating IS NOT NULL AND s.statistic_date < :end
                ORDER BY s.statistic_date DESC, s.id DESC
                """, params, (row, n) -> new RatingObservation(row.getLong("user_id"), row.getLong("account_id"),
                row.getObject("statistic_date", LocalDate.class), row.getInt("rating"), true));
    }
}
