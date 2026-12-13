package org.atms.oj;

import static java.time.DayOfWeek.MONDAY;
import static java.time.temporal.TemporalAdjusters.previousOrSame;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;

import org.atms.auth.AuthError;

/** 校验统计范围、分页和成员筛选。 */
final class TrainingAnalyticsInput {
    private TrainingAnalyticsInput() {}

    /** 按上海自然日解析已结束的周，区间右端为下周一。 */
    static TrainingDateRange completedWeek(String value, LocalDate today) {
        LocalDate latestStart = today.with(previousOrSame(MONDAY)).minusWeeks(1);
        LocalDate start;
        try {
            start = value == null ? latestStart : OjInput.reportDate(value);
        } catch (AuthError.Failure failure) {
            throw AuthError.INVALID_DATE_RANGE.failure();
        }
        if (start.getDayOfWeek() != MONDAY || start.isAfter(latestStart)) {
            throw AuthError.INVALID_DATE_RANGE.failure();
        }
        return new TrainingDateRange(start, start.plusWeeks(1));
    }

    static List<Long> members(List<String> values) {
        if (values == null) {
            return List.of();
        }
        var ids = new LinkedHashSet<Long>();
        for (String value : values) {
            ids.add(OjInput.id(value));
        }
        return List.copyOf(ids);
    }
}
