package org.atms.oj;

import static org.atms.oj.OjData.dayStart;
import static org.atms.oj.OjData.instant;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.atms.oj.OjData.Platform;
import org.atms.oj.OjReportData.Coverage;
import org.atms.oj.OjReportData.Daily;
import org.atms.oj.OjReportData.ReportAccount;
import org.atms.oj.OjReportData.Source;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 以账号归属读取日报，并隔离日报字段和原日终累计字段。 */
@Repository
class OjReportRepository {
    private final JdbcTemplate jdbc;

    /** 使用同一个数据源和事务。 */
    OjReportRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 同一成员已核验的同 Handle 优先使用其绑定 ID。 */
    Optional<ReportAccount> lockVerified(long userId, Platform platform, String username) {
        return jdbc.query("""
                SELECT a.id AS oj_account_id, a.platform, a.oj_username FROM oj_account a
                WHERE a.platform = ? AND a.active_user_id = ? AND a.active_handle_key = LOWER(?)
                FOR UPDATE
                """, (row, n) -> reportAccount(row), platform.name(), userId, username).stream().findFirst();
    }

    /** 用成员和规范用户名唯一键合并并发的手填账号创建。 */
    ReportAccount lockOrCreateManual(long userId, Platform platform, String username, LocalDateTime time) {
        jdbc.update("""
                INSERT INTO oj_account
                    (user_id, platform, identifier, oj_username, created_at, updated_at, account_kind, sync_status)
                VALUES (?, ?, ?, ?, ?, ?, 'MANUAL', 'NOT_APPLICABLE')
                ON DUPLICATE KEY UPDATE id = oj_account.id
                """, userId, platform.name(), username, username, time, time);
        return jdbc.queryForObject("""
                SELECT a.id AS oj_account_id, a.platform, a.oj_username FROM oj_account a
                WHERE a.user_id = ? AND a.platform = ?
                  AND a.manual_username_key = IF(a.platform = 'CODEFORCES', LOWER(?), ?)
                FOR UPDATE
                """, (row, n) -> reportAccount(row), userId, platform.name(), username, username);
    }

    /** 覆盖日报整行，同值重放保留既有写入时间。 */
    void saveDaily(long accountId, LocalDate date, int submissions, int solved, Integer rating, LocalDateTime time) {
        jdbc.update("""
                INSERT INTO oj_statistic
                    (oj_account_id, statistic_date, updated_at, daily_submissions, daily_solved,
                     daily_rating, daily_source, daily_updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 'MANUAL', ?) AS incoming
                ON DUPLICATE KEY UPDATE
                    daily_updated_at = IF(oj_statistic.daily_source = 'MANUAL'
                        AND oj_statistic.daily_submissions <=> incoming.daily_submissions
                        AND oj_statistic.daily_solved <=> incoming.daily_solved
                        AND oj_statistic.daily_rating <=> incoming.daily_rating,
                        oj_statistic.daily_updated_at, incoming.daily_updated_at),
                    daily_submissions = incoming.daily_submissions,
                    daily_solved = incoming.daily_solved, daily_rating = incoming.daily_rating,
                    daily_source = incoming.daily_source
                """, accountId, date, time, submissions, solved, rating, time);
    }

    /** 统一返回本人成员的手填、自动和仍有旧快照的日报。 */
    List<Daily> daily(long userId, Platform platform, Long accountId, LocalDate from, LocalDate to) {
        List<DailyRow> rows = jdbc.query("""
                SELECT s.*, a.platform, a.oj_username, a.submission_covered_from, a.submission_covered_until,
                    a.rating_covered_from, a.rating_covered_until
                FROM oj_account a JOIN oj_statistic s ON s.oj_account_id = a.id
                WHERE a.user_id = ? AND (? IS NULL OR a.platform = ?) AND (? IS NULL OR a.id = ?)
                  AND (? IS NULL OR s.statistic_date >= ?) AND (? IS NULL OR s.statistic_date <= ?)
                ORDER BY s.statistic_date DESC, a.id
                """, this::dailyRow, userId, platform == null ? null : platform.name(),
                platform == null ? null : platform.name(), accountId, accountId, from, from, to, to);
        return rows.stream().map(this::dailyView).toList();
    }

    /** 读取日报和仅供 V3 记录回退使用的覆盖边界。 */
    private DailyRow dailyRow(ResultSet row, int number) throws SQLException {
        String source = row.getString("daily_source");
        return new DailyRow(reportAccount(row), row.getObject("statistic_date", LocalDate.class),
                row.getObject("daily_submissions", Integer.class), row.getObject("daily_solved", Integer.class),
                row.getObject("daily_rating", Integer.class), source == null ? null : Source.valueOf(source),
                row.getObject("daily_updated_at", LocalDateTime.class), row.getObject("rating", Integer.class),
                row.getObject("updated_at", LocalDateTime.class),
                row.getObject("submission_covered_from", LocalDateTime.class),
                row.getObject("submission_covered_until", LocalDateTime.class),
                row.getObject("rating_covered_from", LocalDateTime.class),
                row.getObject("rating_covered_until", LocalDateTime.class));
    }

    /** 旧快照有整日覆盖时，从提交明细恢复同口径日报。 */
    private Daily dailyView(DailyRow row) {
        if (row.source() != null) {
            return dailyView(row, new Counts(row.submissions(), row.solved()), row.rating(), row.source(),
                    row.updatedAt());
        }
        LocalDateTime start = dayStart(row.date());
        LocalDateTime end = dayStart(row.date().plusDays(1));
        if (!covers(row.submissionFrom(), row.submissionUntil(), start, end)) {
            return dailyView(row, new Counts(null, null), null, null, null);
        }
        Counts counts = jdbc.queryForObject("""
                SELECT COUNT(*) AS submissions,
                    COUNT(DISTINCT CASE WHEN verdict = 'ACCEPTED' THEN problem_id END) AS solved,
                    COUNT(CASE WHEN verdict = 'ACCEPTED' AND problem_id IS NULL THEN 1 END) AS unknown_solved
                FROM oj_submission
                WHERE oj_account_id = ? AND submitted_at >= ? AND submitted_at < ?
                """, (result, n) -> new Counts(result.getInt("submissions"),
                result.getLong("unknown_solved") > 0 ? null : result.getInt("solved")),
                row.account().id(), start, end);
        Integer rating = covers(row.ratingFrom(), row.ratingUntil(), start, end) ? row.cumulativeRating() : null;
        return dailyView(row, counts, rating, Source.AUTO, row.snapshotAt());
    }

    /** 为精确日计数、部分可用和缺失提供同一个响应结构。 */
    private Daily dailyView(DailyRow row, Counts counts, Integer rating, Source source, LocalDateTime time) {
        ReportAccount account = row.account();
        Coverage coverage = counts.submissions() == null ? Coverage.MISSING
                : counts.solved() == null ? Coverage.PARTIAL : Coverage.COMPLETE;
        return new Daily(Long.toString(account.id()), account.platform(), account.username(), row.date(),
                counts.submissions(), counts.solved(), rating, source, instant(time), coverage);
    }

    /** 整个左闭右开的上海自然日都在已确认区间内。 */
    private boolean covers(LocalDateTime from, LocalDateTime to, LocalDateTime start, LocalDateTime end) {
        return from != null && to != null && !from.isAfter(start) && !to.isBefore(end);
    }

    /** 从日练或比赛的账号联表行恢复当前账号标识。 */
    private ReportAccount reportAccount(ResultSet row) throws SQLException {
        return new ReportAccount(row.getLong("oj_account_id"), Platform.valueOf(row.getString("platform")),
                row.getString("oj_username"));
    }

    /** 保存的日报字段和 V3 历史记录派生所需的元数据。 */
    private record DailyRow(ReportAccount account, LocalDate date, Integer submissions, Integer solved,
                            Integer rating, Source source, LocalDateTime updatedAt, Integer cumulativeRating,
                            LocalDateTime snapshotAt, LocalDateTime submissionFrom, LocalDateTime submissionUntil,
                            LocalDateTime ratingFrom, LocalDateTime ratingUntil) {}

    /** 分开表示已知的提交数与可能缺失的过题数。 */
    private record Counts(Integer submissions, Integer solved) {}
}
