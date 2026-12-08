package org.atms.attendance;

import static org.atms.attendance.AttendanceData.SHANGHAI;
import static org.atms.auth.AuthError.INVALID_ATTENDANCE_TIME;
import static org.atms.auth.AuthError.INVALID_DATE_RANGE;
import static org.atms.auth.AuthError.INVALID_REQUEST;
import static org.atms.auth.AuthError.INVALID_STATUS;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.atms.auth.AuthError;
import tools.jackson.databind.JsonNode;

/** 校验考勤请求的字符串、ID、时间区间和分页。 */
final class AttendanceInput {
    private static final Pattern POSITIVE_INTEGER = Pattern.compile("[1-9][0-9]{0,18}");
    private static final Pattern ISO_DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    /** 考勤请求的内部校验方法。 */
    private AttendanceInput() {}

    /** 创建请求中的场次资料和可选参与名单。 */
    record Creation(String title, String description, String startAt, String lateAt, String endAt,
                    JsonNode participantUserIds) {}

    /** 本人登记请假的日期和理由。 */
    record LeaveRequest(String leaveDate, String reason) {}

    /** 管理员修正请求中的结果、签到时间和审计原因。 */
    record Correction(String status, String checkInAt, String reason) {}

    /** 可同时用于 DATE 条件和 UTC 时间戳条件的左闭右开区间。 */
    record DateRange(LocalDate start, LocalDate end) {
        /**
         * @return 上海区间起点对应的 UTC 时间
         */
        LocalDateTime utcStart() {
            return start.atStartOfDay(SHANGHAI).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        }

        /**
         * @return 上海区间终点对应的 UTC 时间
         */
        LocalDateTime utcEnd() {
            return end.atStartOfDay(SHANGHAI).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        }
    }

    /** 已校验的页码与页大小。 */
    record Pagination(long page, int size) {
        /**
         * @return 确认页码未越界后可安全使用的零基 SQL 偏移
         */
        long offset() {
            return (page - 1) * size;
        }

        /**
         * @param <T> 列表元素类型
         * @param items 当前页的元素
         * @param total 匹配条件的总行数
         * @return 包含公共页码字段的响应
         */
        <T> AttendanceData.Page<T> result(List<T> items, long total) {
            return new AttendanceData.Page<>(items, page, size, total, Math.ceilDiv(total, size));
        }
    }

    /**
     * 校验字符串 BIGINT 主键。
     *
     * @param value 路径参数或 JSON 字符串主键
     * @return 有符号 BIGINT 范围内的正整数
     */
    static long id(String value) {
        if (value == null || !POSITIVE_INTEGER.matcher(value).matches()) {
            throw INVALID_REQUEST.failure();
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            throw INVALID_REQUEST.failure();
        }
    }

    /**
     * 区分省略名单和显式选择，校验字符串主键并去重。
     *
     * @param values 缺省时为 Java null，显式 JSON null 不属于名单
     * @return 非空的显式 ID 集合，省略时为 null
     */
    static Set<Long> participantIds(JsonNode values) {
        if (values == null) {
            return null;
        }
        if (!values.isArray() || values.isEmpty()) {
            throw INVALID_REQUEST.failure();
        }
        var participants = new HashSet<Long>();
        for (JsonNode value : values) {
            if (!value.isString()) {
                throw INVALID_REQUEST.failure();
            }
            participants.add(id(value.stringValue()));
        }
        return participants;
    }

    /**
     * 读取可选分页参数，校验范围后再计算偏移。
     *
     * @param page 页码，缺省为 1
     * @param pageSize 页大小，缺省为 20
     * @return 校验后的分页参数
     */
    static Pagination pagination(String page, String pageSize) {
        long number = page == null ? 1 : id(page);
        long size = pageSize == null ? 20 : id(pageSize);
        if (size > 100) {
            throw INVALID_REQUEST.failure();
        }
        return new Pagination(number, (int) size);
    }

    /**
     * 解析区间，缺省时使用上海最近 7 个已结束自然日。
     *
     * @param start 可选的起始业务日期
     * @param end 可选的排他终止业务日期
     * @param now 用于确定上海当前日期的 UTC 时间
     * @return 最长 366 天的业务日期区间
     */
    static DateRange range(String start, String end, LocalDateTime now) {
        if (start == null && end == null) {
            LocalDate today = now.atOffset(ZoneOffset.UTC).atZoneSameInstant(SHANGHAI).toLocalDate();
            return new DateRange(today.minusDays(7), today);
        }
        LocalDate first = date(start, INVALID_DATE_RANGE);
        LocalDate last = date(end, INVALID_DATE_RANGE);
        if (!first.isBefore(last) || ChronoUnit.DAYS.between(first, last) > 366) {
            throw INVALID_DATE_RANGE.failure();
        }
        return new DateRange(first, last);
    }

    /**
     * 解析可存储为 MySQL DATE 的严格 ISO 日期。
     *
     * @param value YYYY-MM-DD 格式的输入
     * @param error 非法日期对应的接口错误
     * @return 解析后的自然日
     */
    static LocalDate date(String value, AuthError error) {
        if (value == null || !ISO_DATE.matcher(value).matches()) {
            throw error.failure();
        }
        try {
            LocalDate parsed = LocalDate.parse(value);
            if (parsed.getYear() >= 1000) {
                return parsed;
            }
        } catch (DateTimeParseException ex) {
            throw error.failure();
        }
        throw error.failure();
    }

    /**
     * 将输入中的绝对时间归一到持久化精度。
     *
     * @param value 带时区偏移的时间，缺省时为空
     * @return 毫秒精度的 UTC 时间或 null
     */
    static LocalDateTime time(String value) {
        if (value == null) {
            return null;
        }
        try {
            LocalDateTime parsed = OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime().truncatedTo(ChronoUnit.MILLIS);
            if (parsed.getYear() >= 1000 && parsed.getYear() <= 9999) {
                return parsed;
            }
        } catch (DateTimeException ex) {
            throw INVALID_ATTENDANCE_TIME.failure();
        }
        throw INVALID_ATTENDANCE_TIME.failure();
    }

    /**
     * 校验可存入 utf8mb4 的文本，并保留提交的原始内容。
     *
     * @param value 待校验的字符串
     * @param max 字符数上限
     * @param required 是否要求非空白文本
     * @return 原文本或允许的 null
     */
    static String text(String value, int max, boolean required) {
        if (required && (value == null || value.isBlank())) {
            throw INVALID_REQUEST.failure();
        }
        if (value != null && (value.codePointCount(0, value.length()) > max
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value))) {
            throw INVALID_REQUEST.failure();
        }
        return value;
    }

    /**
     * 校验状态枚举。
     *
     * @param <E> 接口要求的状态枚举类型
     * @param type 允许的状态集合
     * @param value 可选的状态过滤值
     * @return 解析后的状态或 null
     */
    static <E extends Enum<E>> E status(Class<E> type, String value) {
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            throw INVALID_STATUS.failure();
        }
    }
}
