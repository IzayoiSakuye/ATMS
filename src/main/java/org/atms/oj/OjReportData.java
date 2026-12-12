package org.atms.oj;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.atms.oj.OjData.ParticipantType;
import org.atms.oj.OjData.Platform;

/** 本人 OJ 填报的输入与生效记录。 */
final class OjReportData {

    /** 填报模型的命名空间。 */
    private OjReportData() {}

    /** OJ 填报数据的来源。 */
    enum Source { MANUAL, AUTO }

    /** 自然日的计数可用性，Rating 可独立为空。 */
    enum Coverage { COMPLETE, PARTIAL, MISSING }

    /** 日报整行覆盖。Rating 字段必须出现，可显式置空。 */
    record DailyInput(String platform, String ojUsername, LocalDate statisticDate,
                      Integer dailySubmissions, Integer dailySolved,
                      @JsonProperty(value = "rating", required = true) Integer rating) {}

    /** 对本人有效 CF 绑定的单日刷新请求。 */
    record RefreshInput(String accountId, LocalDate statisticDate) {}

    /** 持久化的请求日期与本次入队标记。 */
    record RefreshRequest(LocalDate date, LocalDateTime requestedAt) {}

    /** 本人账号的可见信息。 */
    record ReportAccount(long id, Platform platform, String username) {}

    /** 单个账号在指定自然日唯一生效的日报。 */
    record Daily(String accountId, Platform platform, String ojUsername, LocalDate statisticDate,
                 Integer dailySubmissions, Integer dailySolved, Integer rating,
                 Source source, Instant updatedAt, Coverage coverage) {}

    /** 可填写的比赛信息。外部 ID 与官方成绩允许缺失。 */
    record ContestFields(String contestId, String contestName, LocalDate contestDate,
                         Instant contestStartAt, Instant contestEndAt, ParticipantType participantType,
                         Integer solvedCount, Integer totalProblems, Integer contestRank, Integer penalty,
                         BigDecimal score, Integer oldRating, Integer newRating, String contestUrl,
                         Integer upsolvedCount) {}

    /** 比赛补录通过系统主键访问，响应保留账号和原始成绩。 */
    record Contest(String reportId, String accountId, Platform platform, String ojUsername,
                   @JsonUnwrapped ContestFields fields, Source source, Instant updatedAt) {}
}
