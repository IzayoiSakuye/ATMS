package org.atms.analytics;

import java.time.LocalDate;
import java.util.List;

/** 管理员周报的训练计数与覆盖投影，周首和周末日期均含当天。 */
record TrainingWeeklyReport(LocalDate weekStart, LocalDate weekEnd, String timeZone, int teamSize,
                            int membersWithReports, Activity totals, List<TeamDay> daily, List<MemberWeek> members,
                            String metricDescription, String summary) {

    /** 各指标分别汇总可确认值，两项计数均允许为空。 */
    record Activity(Long submissions, Long dailySolved, ReportCoverage coverage) {}

    /** 成员与日期组合的覆盖，有部分或完整数据的组合均计入 recordedSlots。 */
    record ReportCoverage(long recordedSlots, long expectedSlots, long completeSlots, long partialSlots,
                          long missingSlots) {}

    /** 单个上海自然日的全队汇总。 */
    record TeamDay(LocalDate statisticDate, Activity totals) {}

    /** 单个在队成员的全周汇总。 */
    record MemberWeek(String userId, String nickname, Activity totals) {}
}
