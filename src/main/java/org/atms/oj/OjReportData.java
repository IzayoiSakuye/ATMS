package org.atms.oj;

import java.time.Instant;
import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonProperty;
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

    /** 本人账号的可见信息。 */
    record ReportAccount(long id, Platform platform, String username) {}

    /** 单个账号在指定自然日唯一生效的日报。 */
    record Daily(String accountId, Platform platform, String ojUsername, LocalDate statisticDate,
                 Integer dailySubmissions, Integer dailySolved, Integer rating,
                 Source source, Instant updatedAt, Coverage coverage) {}
}
