package org.atms.oj;

import static org.atms.oj.OjData.dayStart;
import static org.atms.oj.OjData.instant;
import static org.atms.oj.OjData.utc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Arrays;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.atms.auth.AuthError;
import org.atms.oj.OjData.Account;
import org.atms.oj.OjData.ParticipantType;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjReportData.Contest;
import org.atms.oj.OjReportData.ContestFields;
import org.atms.oj.OjReportData.Coverage;
import org.atms.oj.OjReportData.Daily;
import org.atms.oj.OjReportData.RefreshRequest;
import org.atms.oj.OjReportData.ReportAccount;
import org.atms.oj.OjReportData.Source;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreatorFactory;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/** 以账号归属读取日报，并隔离日报字段和原日终累计字段。 */
@Repository
class OjReportRepository {
    private static final String CONTESTS = """
            SELECT c.*, a.platform, a.oj_username
            FROM oj_account a JOIN oj_contests c ON c.oj_account_id = a.id
            WHERE a.user_id = ? AND c.source = 'MANUAL'
            """;
    private static final String CONTEST_VALUES = """
            contest_id = ?, contest_name = ?, contest_date = ?, contest_start_at = ?, contest_end_at = ?,
            participant_type = ?, solved_count = ?, total_problems = ?, contest_rank = ?, penalty = ?,
            score = ?, old_rating = ?, new_rating = ?, contest_url = ?, upsolved_count = ?, updated_at = ?
            """;

    private final JdbcTemplate jdbc;

    /** 使用同一个数据源和事务。 */
    OjReportRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 优先使用同 Handle 的核验绑定，选用手填账号时也防止当前绑定在写入期间改名。 */
    Optional<ReportAccount> lockVerified(long userId, Platform platform, String username) {
        return jdbc.query("""
                SELECT a.id AS oj_account_id, a.platform, a.oj_username,
                    a.active_handle_key = LOWER(?) AS matches_handle
                FROM oj_account a WHERE a.platform = ? AND a.active_user_id = ?
                FOR UPDATE
                """, row -> row.next() && row.getBoolean("matches_handle")
                        ? Optional.of(reportAccount(row)) : Optional.empty(), username, platform.name(), userId);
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
                        AND oj_statistic.refresh_requested_at IS NULL
                        AND oj_statistic.daily_submissions <=> incoming.daily_submissions
                        AND oj_statistic.daily_solved <=> incoming.daily_solved
                        AND oj_statistic.daily_rating <=> incoming.daily_rating,
                        oj_statistic.daily_updated_at, incoming.daily_updated_at),
                    daily_submissions = incoming.daily_submissions,
                    daily_solved = incoming.daily_solved, daily_rating = incoming.daily_rating,
                    daily_source = incoming.daily_source, refresh_requested_at = NULL
                """, accountId, date, time, submissions, solved, rating, time);
    }

    /** 在绑定行锁下创建或更新目标日报的待刷新标记。 */
    void requestRefresh(long accountId, LocalDate date, LocalDateTime time) {
        jdbc.update("""
                INSERT INTO oj_statistic (oj_account_id, statistic_date, updated_at, refresh_requested_at)
                VALUES (?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE refresh_requested_at = incoming.refresh_requested_at
                """, accountId, date, time, time);
    }

    /** 一次绑定同步至多携带一条刷新请求。调用方持有绑定行锁。 */
    Optional<RefreshRequest> pendingRefresh(long accountId) {
        return jdbc.query("""
                SELECT statistic_date, refresh_requested_at FROM oj_statistic
                WHERE oj_account_id = ? AND refresh_requested_at IS NOT NULL
                """, (row, n) -> new RefreshRequest(row.getObject("statistic_date", LocalDate.class),
                row.getObject("refresh_requested_at", LocalDateTime.class)), accountId).stream().findFirst();
    }

    /** 失败或标识变化时只取消当前任务匹配的日期及标记。 */
    void clearRefresh(long accountId, RefreshRequest refresh) {
        if (refresh != null) {
            jdbc.update("""
                    UPDATE oj_statistic SET refresh_requested_at = NULL
                    WHERE oj_account_id = ? AND statistic_date = ? AND refresh_requested_at = ?
                    """, accountId, refresh.date(), refresh.requestedAt());
        }
    }

    /** 以同一事务覆盖仍有刷新资格的日报及同一外部账号的旧手填。 */
    void publishRefresh(Account account, String handle, RefreshRequest refresh, int submissions, int solved,
                        Integer rating, LocalDateTime time) {
        int changed = jdbc.update("""
                UPDATE oj_statistic
                SET daily_submissions = ?, daily_solved = ?, daily_rating = ?, daily_source = 'AUTO',
                    daily_updated_at = ?, refresh_requested_at = NULL
                WHERE oj_account_id = ? AND statistic_date = ? AND refresh_requested_at = ?
                """, submissions, solved, rating, time, account.id(), refresh.date(), refresh.requestedAt());
        if (changed != 1) {
            throw AuthError.INVALID_STATE_TRANSITION.failure();
        }
        jdbc.update("""
                UPDATE oj_statistic s JOIN oj_account a ON a.id = s.oj_account_id
                SET s.daily_submissions = NULL, s.daily_solved = NULL, s.daily_rating = NULL,
                    s.daily_source = NULL, s.daily_updated_at = NULL
                WHERE a.user_id = ? AND a.platform = ? AND a.id <> ?
                    AND LOWER(a.oj_username) COLLATE utf8mb4_bin = LOWER(?)
                    AND s.statistic_date = ? AND s.daily_source = 'MANUAL'
                """, account.userId(), account.platform().name(), account.id(), handle, refresh.date());
    }

    /** 统一返回本人成员的手填、自动和仍有旧快照的日报。 */
    List<Daily> daily(long userId, Platform platform, Long accountId, LocalDate from, LocalDate to) {
        String platformName = platform == null ? null : platform.name();
        List<DailyRow> rows = jdbc.query("""
                SELECT s.*, a.platform, a.oj_username, a.submission_covered_from, a.submission_covered_until,
                    a.rating_covered_from, a.rating_covered_until
                FROM oj_account a JOIN oj_statistic s ON s.oj_account_id = a.id
                WHERE a.user_id = ? AND (s.daily_source IS NOT NULL OR s.source IS NOT NULL)
                  AND (? IS NULL OR a.platform = ?) AND (? IS NULL OR a.id = ?)
                  AND (? IS NULL OR s.statistic_date >= ?) AND (? IS NULL OR s.statistic_date <= ?)
                ORDER BY s.statistic_date DESC, a.id
                """, this::dailyRow, userId, platformName, platformName, accountId, accountId, from, from, to, to);
        return rows.stream().map(this::dailyView).toList();
    }

    /** 查询本人比赛补录。历史绑定的记录仍由其原成员查看。 */
    List<Contest> contests(long userId, Platform platform, Long accountId, LocalDate from, LocalDate to) {
        String platformName = platform == null ? null : platform.name();
        return jdbc.query(CONTESTS + """
                  AND (? IS NULL OR a.platform = ?) AND (? IS NULL OR a.id = ?)
                  AND (? IS NULL OR c.contest_date >= ?) AND (? IS NULL OR c.contest_date <= ?)
                ORDER BY c.contest_date DESC, c.id DESC
                """, this::contestRow, userId, platformName, platformName, accountId, accountId, from, from, to, to);
    }

    /** 用成员和系统主键锁定一条手填比赛记录。 */
    Optional<Contest> contest(long userId, long reportId, boolean lock) {
        return jdbc.query(CONTESTS + " AND c.id = ?" + (lock ? " FOR UPDATE" : ""),
                this::contestRow, userId, reportId).stream().findFirst();
    }

    /** 原子创建比赛补录，返回内部记录 ID。 */
    long insertContest(long accountId, ContestFields fields, LocalDateTime time) {
        var keys = new GeneratedKeyHolder();
        var statement = new PreparedStatementCreatorFactory(
                "INSERT INTO oj_contests SET " + CONTEST_VALUES + ", oj_account_id = ?, source = 'MANUAL'",
                Types.VARCHAR, Types.VARCHAR, Types.DATE, Types.TIMESTAMP, Types.TIMESTAMP, Types.VARCHAR,
                Types.INTEGER, Types.INTEGER, Types.INTEGER, Types.INTEGER, Types.DECIMAL, Types.INTEGER,
                Types.INTEGER, Types.VARCHAR, Types.INTEGER, Types.TIMESTAMP, Types.BIGINT);
        statement.setGeneratedKeysColumnNames("id");
        jdbc.update(statement.newPreparedStatementCreator(contestValues(fields, time, accountId)), keys);
        Number id = keys.getKey();
        if (id == null) {
            throw AuthError.INTERNAL_ERROR.failure();
        }
        return id.longValue();
    }

    /** 更新调用方在同一事务中已按本人归属锁定的记录。 */
    void updateContest(long reportId, ContestFields fields, LocalDateTime time) {
        jdbc.update("UPDATE oj_contests SET " + CONTEST_VALUES + " WHERE id = ? AND source = 'MANUAL'",
                contestValues(fields, time, reportId).toArray());
    }

    /** 将相同的比赛输入映射用于创建和更正。 */
    private List<Object> contestValues(ContestFields fields, LocalDateTime time, long id) {
        return Arrays.asList(fields.contestId(), fields.contestName(), fields.contestDate(),
                fields.contestStartAt() == null ? null : utc(fields.contestStartAt()),
                fields.contestEndAt() == null ? null : utc(fields.contestEndAt()), fields.participantType().name(),
                fields.solvedCount(), fields.totalProblems(), fields.contestRank(), fields.penalty(), fields.score(),
                fields.oldRating(), fields.newRating(), fields.contestUrl(), fields.upsolvedCount(), time, id);
    }

    /** 转换手填比赛行，保留空值和内部记录 ID。 */
    private Contest contestRow(ResultSet row, int number) throws SQLException {
        ReportAccount account = reportAccount(row);
        var fields = new ContestFields(row.getString("contest_id"), row.getString("contest_name"),
                row.getObject("contest_date", LocalDate.class),
                instant(row.getObject("contest_start_at", LocalDateTime.class)),
                instant(row.getObject("contest_end_at", LocalDateTime.class)),
                ParticipantType.valueOf(row.getString("participant_type")),
                row.getObject("solved_count", Integer.class), row.getObject("total_problems", Integer.class),
                row.getObject("contest_rank", Integer.class), row.getObject("penalty", Integer.class),
                row.getBigDecimal("score"), row.getObject("old_rating", Integer.class),
                row.getObject("new_rating", Integer.class), row.getString("contest_url"),
                row.getObject("upsolved_count", Integer.class));
        return new Contest(Long.toString(row.getLong("id")), Long.toString(account.id()), account.platform(),
                account.username(), fields, Source.MANUAL, instant(row.getObject("updated_at", LocalDateTime.class)));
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
