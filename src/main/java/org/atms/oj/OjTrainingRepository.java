package org.atms.oj;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

import org.atms.oj.OjData.Platform;
import org.atms.oj.OjData.RatedContest;
import org.atms.oj.OjData.Snapshot;
import org.atms.oj.OjData.Submission;
import org.atms.oj.OjData.Verdict;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 保存去重后的训练记录及个人主页使用的日终快照。 */
@Repository
class OjTrainingRepository {
    private static final int BATCH_SIZE = 250;
    private static final TypeReference<Map<String, Integer>> DISTRIBUTION = new TypeReference<>() {};
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    /** 复用 JDBC 连接和应用的 JSON 编解码器。 */
    OjTrainingRepository(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** 必要时把增量扫描退回仍在评测的旧提交。 */
    LocalDateTime earliestPending(long accountId) {
        return jdbc.queryForObject("""
                SELECT MIN(submitted_at) FROM oj_submission WHERE oj_account_id = ? AND verdict = 'PENDING'
                """, LocalDateTime.class, accountId);
    }

    /** 以绑定 ID 与平台提交 ID 幂等更新明细，保留最初入库时间。 */
    void upsertSubmissions(long accountId, List<Submission> submissions, LocalDateTime now) {
        batch("""
                INSERT INTO oj_submission
                    (oj_account_id, submission_id, problem_id, contest_id, problem_name, difficulty, tags,
                     verdict, submitted_at, participant_type, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE problem_id = incoming.problem_id, contest_id = incoming.contest_id,
                    problem_name = incoming.problem_name, difficulty = incoming.difficulty, tags = incoming.tags,
                    verdict = incoming.verdict, submitted_at = incoming.submitted_at,
                    participant_type = incoming.participant_type, updated_at = incoming.updated_at
                """, submissions, item -> new Object[]{accountId, Long.toString(item.id()), item.problemId(),
                item.contestId(), item.name(), item.difficulty(), json.writeValueAsString(item.tags()),
                item.verdict().name(), item.time(), item.participantType().name(), now, now});
    }

    /** 以比赛 ID 保存 Rated 记录，元数据暂缺时保留之前已知的时刻。 */
    void upsertContests(long accountId, List<RatedContest> contests) {
        batch("""
                INSERT INTO oj_contests
                    (oj_account_id, contest_id, contest_name, contest_start_at, contest_end_at, participant_type,
                     contest_rank, old_rating, new_rating, updated_at)
                VALUES (?, ?, ?, ?, ?, 'OFFICIAL', ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE contest_name = incoming.contest_name,
                    contest_start_at = COALESCE(incoming.contest_start_at, oj_contests.contest_start_at),
                    contest_end_at = COALESCE(incoming.contest_end_at, oj_contests.contest_end_at),
                    contest_rank = incoming.contest_rank, old_rating = incoming.old_rating,
                    new_rating = incoming.new_rating, updated_at = incoming.updated_at
                """, contests, item -> new Object[]{accountId, item.id(), item.name(), item.start(), item.end(),
                item.rank(), item.oldRating(), item.newRating(), item.settledAt()});
    }

    /** 元数据补齐后，移除已确认归属窗口以外的暂存未知日期记录。 */
    void removeUnattributed(long accountId, List<String> outsideContestIds) {
        batch("""
                DELETE FROM oj_contests
                WHERE oj_account_id = ? AND contest_id = ? AND participant_type = 'OFFICIAL'
                  AND source = 'AUTO' AND contest_start_at IS NULL
                """, outsideContestIds, contestId -> new Object[]{accountId, contestId});
    }

    /** 仅在没有相关未知开赛时间时确认 Rating 区间。 */
    boolean hasUndatedContests(long accountId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM oj_contests
                               WHERE oj_account_id = ? AND source = 'AUTO' AND contest_start_at IS NULL)
                """, Boolean.class, accountId));
    }

    /** 按提交发生时间读取快照聚合所需的字段。 */
    void forEachSubmission(long accountId, LocalDateTime from, LocalDateTime until, Consumer<Sample> consumer) {
        jdbc.query("""
                SELECT submitted_at, problem_id, difficulty, verdict FROM oj_submission
                WHERE oj_account_id = ? AND submitted_at >= ? AND submitted_at < ?
                ORDER BY submitted_at, id
                """, (RowCallbackHandler) row -> consumer.accept(new Sample(
                row.getObject("submitted_at", LocalDateTime.class), row.getString("problem_id"),
                row.getString("difficulty"), Verdict.valueOf(row.getString("verdict")))), accountId, from, until);
    }

    /** 读取开赛和结算时刻均可确认的 Rating 点。 */
    List<RatingPoint> ratingPoints(long accountId, LocalDateTime from, LocalDateTime until) {
        return jdbc.query("""
                SELECT contest_id, contest_start_at, updated_at, new_rating FROM oj_contests
                WHERE oj_account_id = ? AND contest_start_at >= ? AND contest_start_at < ?
                  AND source = 'AUTO' AND updated_at < ? AND new_rating IS NOT NULL
                """, (rs, row) -> new RatingPoint(rs.getString("contest_id"),
                rs.getObject("contest_start_at", LocalDateTime.class), rs.getObject("updated_at", LocalDateTime.class),
                rs.getInt("new_rating")), accountId, from, until, until);
    }

    /** 批量写入累计快照，重复同步不会创建同日的第二条记录。 */
    void upsertSnapshots(long accountId, List<DailyTotals> snapshots, LocalDateTime now) {
        batch("""
                INSERT INTO oj_statistic
                    (oj_account_id, statistic_date, total_solved, total_submissions, rating,
                     difficulty_distribution, source, updated_at, daily_solved, daily_submissions, daily_rating,
                     daily_source, daily_updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 'AUTO', ?, ?, ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE
                    updated_at = IF(oj_statistic.total_solved <=> incoming.total_solved
                                    AND oj_statistic.total_submissions <=> incoming.total_submissions
                                    AND oj_statistic.rating <=> incoming.rating
                                    AND oj_statistic.difficulty_distribution <=> incoming.difficulty_distribution,
                                    oj_statistic.updated_at, incoming.updated_at),
                    total_solved = incoming.total_solved, total_submissions = incoming.total_submissions,
                    rating = incoming.rating, difficulty_distribution = incoming.difficulty_distribution,
                    source = incoming.source,
                    daily_updated_at = CASE
                        WHEN oj_statistic.daily_source = 'MANUAL' OR incoming.daily_source IS NULL
                            THEN oj_statistic.daily_updated_at
                        WHEN oj_statistic.daily_source = 'AUTO'
                            AND oj_statistic.daily_solved <=> incoming.daily_solved
                            AND oj_statistic.daily_submissions <=> incoming.daily_submissions
                            AND oj_statistic.daily_rating <=> incoming.daily_rating
                            THEN oj_statistic.daily_updated_at
                        ELSE incoming.daily_updated_at END,
                    daily_solved = IF(oj_statistic.daily_source = 'MANUAL' OR incoming.daily_source IS NULL,
                                      oj_statistic.daily_solved, incoming.daily_solved),
                    daily_submissions = IF(oj_statistic.daily_source = 'MANUAL' OR incoming.daily_source IS NULL,
                                            oj_statistic.daily_submissions, incoming.daily_submissions),
                    daily_rating = IF(oj_statistic.daily_source = 'MANUAL' OR incoming.daily_source IS NULL,
                                      oj_statistic.daily_rating, incoming.daily_rating),
                    daily_source = IF(oj_statistic.daily_source = 'MANUAL' OR incoming.daily_source IS NULL,
                                      oj_statistic.daily_source, incoming.daily_source)
                """, snapshots, item -> new Object[]{accountId, item.date(), item.solved(), item.submissions(),
                item.rating(), item.difficulty() == null ? null : json.writeValueAsString(item.difficulty()), now,
                item.dailySolved(), item.dailySubmissions(), item.dailyRating(),
                item.dailySubmissions() == null ? null : "AUTO", item.dailySubmissions() == null ? null : now});
    }

    /** 将批量参数分块，避免将大窗口的数据同时编码为 JDBC 参数。 */
    private <T> void batch(String sql, List<T> rows, Function<T, Object[]> parameters) {
        for (int from = 0; from < rows.size(); from += BATCH_SIZE) {
            int until = Math.min(rows.size(), from + BATCH_SIZE);
            jdbc.batchUpdate(sql, rows.subList(from, until).stream().map(parameters).toList());
        }
    }

    /** 在同一个查询中读取当前有效绑定及其最新已发布快照。 */
    Optional<Snapshot> latest(long userId, Platform platform) {
        return jdbc.query("""
                SELECT s.*, a.platform
                FROM oj_account a JOIN oj_statistic s ON s.oj_account_id = a.id
                WHERE a.active_user_id = ? AND a.platform = ? AND s.source IS NOT NULL
                ORDER BY s.statistic_date DESC
                LIMIT 1
                """, this::snapshot, userId, platform.name()).stream().findFirst();
    }

    /** 将本地日终记录转换为响应，只有确认累计字段齐备时才标记完整。 */
    private Snapshot snapshot(ResultSet row, int number) throws SQLException {
        String distribution = row.getString("difficulty_distribution");
        Integer solved = row.getObject("total_solved", Integer.class);
        Integer submissions = row.getObject("total_submissions", Integer.class);
        return new Snapshot(row.getObject("statistic_date", LocalDate.class), solved, submissions,
                row.getObject("rating", Integer.class),
                distribution == null ? null : json.readValue(distribution, DISTRIBUTION),
                row.getString("source"), solved != null && submissions != null,
                OjData.instant(row.getObject("updated_at", LocalDateTime.class)),
                Long.toString(row.getLong("oj_account_id")), Platform.valueOf(row.getString("platform")));
    }

    /** 累计快照聚合所需的单条提交。 */
    record Sample(LocalDateTime time, String problemId, String difficulty, Verdict verdict) {}

    /** 有日期归属且已结算的比赛结果。 */
    record RatingPoint(String id, LocalDateTime start, LocalDateTime settled, int rating) {
        /** 该比赛的 Rating 最早可进入日终快照的时刻。 */
        LocalDateTime availableAt() {
            return start.isAfter(settled) ? start : settled;
        }
    }

    /** 按已结束业务日期写入的累计数据。 */
    record DailyTotals(LocalDate date, Integer solved, int submissions, Integer rating,
                       Map<String, Integer> difficulty, Integer dailySolved, Integer dailySubmissions, Integer dailyRating) {}
}
