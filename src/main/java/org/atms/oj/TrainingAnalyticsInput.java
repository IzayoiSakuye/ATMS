package org.atms.oj;

import static java.time.DayOfWeek.MONDAY;
import static java.time.temporal.TemporalAdjusters.previousOrSame;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;

import org.atms.auth.AuthError;
import org.atms.oj.TrainingAnalyticsData.DateRange;

/** 校验统计范围、分页和成员筛选。 */
final class TrainingAnalyticsInput {
    private TrainingAnalyticsInput() {}

    static DateRange range(String from, String to, LocalDate defaultFrom, LocalDate defaultTo) {
        if (from == null && to == null) {
            return new DateRange(defaultFrom, defaultTo);
        }
        LocalDate start;
        LocalDate end;
        try {
            start = OjInput.reportDate(from);
            end = OjInput.reportDate(to);
        } catch (AuthError.Failure failure) {
            throw AuthError.INVALID_DATE_RANGE.failure();
        }
        if (start == null || end == null || !start.isBefore(end) || start.plusDays(366).isBefore(end)) {
            throw AuthError.INVALID_DATE_RANGE.failure();
        }
        return new DateRange(start, end);
    }

    /** 按上海自然日解析已结束的周，区间右端为下周一。 */
    static DateRange completedWeek(String value, LocalDate today) {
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
        return new DateRange(start, start.plusWeeks(1));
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

    static int positive(String value, int defaultValue, int max) {
        if (value == null) {
            return defaultValue;
        }
        long parsed = OjInput.id(value);
        if (parsed > max) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        return (int) parsed;
    }
}
