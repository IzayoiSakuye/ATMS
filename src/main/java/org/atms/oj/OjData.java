package org.atms.oj;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 定义 OJ 模块的领域对象及个人主页需要的响应。 */
public final class OjData {
    /** 训练数据统计使用的业务时区。 */
    public static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    /** OJ 模型及时间转换的命名空间。 */
    private OjData() {}

    /** 已开放的平台。 */
    public enum Platform { CODEFORCES, LUOGU, NOWCODER, ATCODER, LEETCODE, HUTOJ, QOJ, OTHER }

    /** 最新同步任务的持久化状态。 */
    enum SyncStatus { PENDING, RUNNING, SUCCESS, FAILED }

    /** 供客户端发现首版支持的 OJ 能力。 */
    record PlatformView(Platform platform, String displayName, String identifierType, String identifierLabel,
                        boolean autoSyncSupported, List<String> capabilities) {}

    /** 上游核验取得的公开账号资料。 */
    record Profile(String handle, String externalId, Integer rating, Integer maxRating, String title) {}

    /** 平台无关的规范化提交结果。 */
    enum Verdict {
        ACCEPTED, WRONG_ANSWER, TIME_LIMIT_EXCEEDED, MEMORY_LIMIT_EXCEEDED, RUNTIME_ERROR,
        COMPILATION_ERROR, PENDING, PARTIAL, OTHER, UNKNOWN
    }

    /** 平台无关的参赛方式。 */
    public enum ParticipantType { OFFICIAL, VIRTUAL, PRACTICE, OUT_OF_COMPETITION, MANAGER, OTHER, UNKNOWN }

    /** 带稳定外部标识和提交时间的公开提交。 */
    record Submission(long id, String problemId, String contestId, String name, String difficulty,
                      List<String> tags, Verdict verdict, LocalDateTime time, ParticipantType participantType) {}

    /** Rated 比赛和已知的开赛、结束及结算时间。 */
    record RatedContest(String id, String name, LocalDateTime start, LocalDateTime end,
                        LocalDateTime settledAt, int rank, int oldRating, int newRating) {}

    /** 绑定行和上次成功发布的覆盖边界。 */
    record Account(long id, long userId, Platform platform, String identifier, Profile profile,
                   LocalDateTime createdAt, LocalDateTime updatedAt, LocalDateTime unboundAt,
                   Long lastSubmissionId, SyncStatus status, boolean historyComplete,
                   LocalDateTime submissionFrom, LocalDateTime submissionUntil,
                   LocalDateTime ratingFrom, LocalDateTime ratingUntil, String errorCode, String errorMessage) {
        /** 转换为绑定列表及写入响应。 */
        AccountView view() {
            return new AccountView(Long.toString(id), Long.toString(userId), platform, identifier, profile.handle(),
                    profile.externalId(), profile.rating(), profile.maxRating(), profile.title(),
                    unboundAt == null ? "ACTIVE" : "UNBOUND", status, historyComplete,
                    instant(createdAt), instant(updatedAt));
        }

        /** 将成功覆盖区间与最近任务状态一起返回。 */
        SyncView syncView() {
            return new SyncView(Long.toString(id), status, historyComplete, instant(updatedAt),
                    instant(submissionFrom), instant(submissionUntil), instant(ratingFrom), instant(ratingUntil),
                    errorCode, errorMessage);
        }
    }

    /** 绑定接口公开的本地资料。 */
    record AccountView(String id, String userId, Platform platform, String identifier, String ojUsername,
                       String ojUserId, Integer currentRating, Integer maxRating, String ratingTitle,
                       String bindingStatus, SyncStatus syncStatus, boolean historyComplete,
                       Instant createdAt, Instant updatedAt) {}

    /** 绑定结果用于区分新建与重复请求。 */
    record BindResult(AccountView account, boolean created) {}

    /** 异步入队成功的响应。 */
    record Queued(String accountId, SyncStatus syncStatus) {}

    /** 管理员全队入队结果。 */
    record BatchQueued(int acceptedCount, int skippedCount) {}

    /** 同步状态及已发布区间。 */
    record SyncView(String accountId, SyncStatus syncStatus, boolean historyComplete, Instant updatedAt,
                    Instant submissionCoveredFrom, Instant submissionCoveredUntil, Instant ratingCoveredFrom,
                    Instant ratingCoveredUntil, String lastErrorCode, String lastErrorMessage) {}

    /** 个人主页所需的最新日终快照。 */
    record Snapshot(LocalDate statisticDate, Integer totalSolved, Integer totalSubmissions, Integer rating,
                    Map<String, Integer> difficultyDistribution, String source, boolean dataComplete,
                    Instant updatedAt, String accountId, Platform platform) {}

    /** 最新日终统计，无快照时不填充累计量。 */
    record Latest(String userId, List<Snapshot> platforms, Integer totalSolved, Integer totalSubmissions,
                  boolean dataComplete) {}

    /** 以规范形式比较 Handle，保留原始大小写用于展示。 */
    static String handleKey(String handle) {
        return handle.toLowerCase(Locale.ROOT);
    }

    /** 获取毫秒精度的 UTC 数据库时间。 */
    public static LocalDateTime now() {
        return utc(Instant.now().truncatedTo(ChronoUnit.MILLIS));
    }

    /** 绝对时间转换为数据库使用的 UTC 无偏移时间。 */
    static LocalDateTime utc(Instant time) {
        return LocalDateTime.ofInstant(time, ZoneOffset.UTC);
    }

    /** 将可能为空的数据库时间转回绝对时间。 */
    public static Instant instant(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }

    /** 将上海自然日零点转换为对应的 UTC 时刻。 */
    public static LocalDateTime dayStart(LocalDate date) {
        return utc(date.atStartOfDay(SHANGHAI).toInstant());
    }

    /** 获取 UTC 时刻对应的上海自然日。 */
    public static LocalDate businessDate(LocalDateTime time) {
        return instant(time).atZone(SHANGHAI).toLocalDate();
    }
}
