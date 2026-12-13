package org.atms.oj;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.atms.auth.AuthError;

/** 训练分析与排行共用的上海自然日区间，结束日期不计入。 */
public record TrainingDateRange(LocalDate startDate, LocalDate endDate) {
    /** 校验请求指定的起止日期，或使用调用方给出的默认区间。 */
    public static TrainingDateRange parse(String from, String to, LocalDate defaultFrom, LocalDate defaultTo) {
        if (from == null && to == null) {
            return new TrainingDateRange(defaultFrom, defaultTo);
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
        return new TrainingDateRange(start, end);
    }

    /** 返回区间内包含的自然日数。 */
    public int days() {
        return Math.toIntExact(ChronoUnit.DAYS.between(startDate, endDate));
    }

    /** 按日期升序列出区间内的每个自然日。 */
    public List<LocalDate> dates() {
        return startDate.datesUntil(endDate).toList();
    }
}
