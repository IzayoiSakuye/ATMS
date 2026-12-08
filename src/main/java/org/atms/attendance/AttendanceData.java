package org.atms.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** 定义考勤的持久化快照、业务状态和对外数据。 */
final class AttendanceData {
    static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    /** 提供考勤的时间转换及数据类型。 */
    private AttendanceData() {}

    /**
     * 以数据库精度取得服务端时间。
     *
     * @return 表示 UTC 的毫秒级时间
     */
    static LocalDateTime now() {
        return LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    /**
     * 为数据库中的 UTC 时间添加响应所需的时区偏移。
     *
     * @param utc 可为空的数据库时间
     * @return 带 UTC 偏移的时间或 null
     */
    static OffsetDateTime apiTime(LocalDateTime utc) {
        return utc == null ? null : utc.atOffset(ZoneOffset.UTC);
    }

    /** 场次的四种对外状态。 */
    enum SessionStatus {
        SCHEDULED, ACTIVE, CLOSED, CANCELLED;

        /**
         * 将持久化终态和服务端时间合并为当前状态。
         *
         * @param start 场次 UTC 开始时间
         * @param end 场次 UTC 截止时间
         * @param now 用于判断签到窗口的 UTC 时间
         * @return 请求当前可见的场次状态
         */
        SessionStatus at(LocalDateTime start, LocalDateTime end, LocalDateTime now) {
            return switch (this) {
                case CLOSED, CANCELLED -> this;
                case SCHEDULED, ACTIVE -> {
                    if (now.isBefore(start)) {
                        yield SCHEDULED;
                    }
                    yield now.isBefore(end) ? ACTIVE : CLOSED;
                }
            };
        }
    }

    /** 固定参与名单中的考勤结果。 */
    enum RecordStatus {
        PENDING, PRESENT, LATE, ABSENT, LEAVE
    }

    /** 保留状态计算和结案所需的场次字段。 */
    record SessionSnapshot(long id, String title, String description, long createdBy, LocalDateTime startAt,
                   LocalDateTime lateAt, LocalDateTime endAt, LocalDateTime closedAt, SessionStatus storedStatus) {
        /**
         * 将持久化终态和服务端时间合并为当前状态。
         *
         * @param now 用于判断签到窗口的 UTC 时间
         * @return 请求当前可见的场次状态
         */
        SessionStatus statusAt(LocalDateTime now) {
            return storedStatus.at(startAt, endAt, now);
        }

        /**
         * 判定已满足签到窗口的时间属于正常还是迟到。
         *
         * @param time UTC 签到时间
         * @return 正常或迟到的记录状态
         */
        RecordStatus checkInStatus(LocalDateTime time) {
            return lateAt != null && !time.isBefore(lateAt) ? RecordStatus.LATE : RecordStatus.PRESENT;
        }

        /**
         * 省略存储字段并将主键和时间转换为 API 格式。
         *
         * @param now 本次请求使用的 UTC 时间
         * @return 第 7 节共用的场次响应字段
         */
        SessionView view(LocalDateTime now) {
            return new SessionView(Long.toString(id), title, description, Long.toString(createdBy),
                    apiTime(startAt), apiTime(lateAt), apiTime(endAt), statusAt(now));
        }
    }

    /** 用于写入及响应转换的参与记录快照。 */
    record Entry(long id, long userId, long sessionId, RecordStatus status, LocalDateTime checkInAt) {
        /**
         * 生成只包含考勤结果的记录响应。
         *
         * @return 使用字符串 ID 的考勤记录
         */
        RecordView view() {
            return new RecordView(Long.toString(id), Long.toString(userId), Long.toString(sessionId), status,
                    apiTime(checkInAt));
        }
    }

    /** 所有场次响应的公共字段。 */
    record SessionView(String id, String title, String description, String createdBy, OffsetDateTime startAt,
                       OffsetDateTime lateAt, OffsetDateTime endAt, SessionStatus status) {}

    /** 创建结果包含固定的应参加人数。 */
    record CreatedSession(@JsonUnwrapped SessionView session, long expectedCount) {}

    /** 列表只附带当前用户的记录。 */
    record ListedSession(@JsonUnwrapped SessionView session, RecordView myRecord) {}

    /** 从场次记录实时查询的各状态计数。 */
    record Counts(long expectedCount, long presentCount, long lateCount, long absentCount, long leaveCount) {}

    /** 详情包含场次、实时汇总和本人结果。 */
    record SessionDetails(@JsonUnwrapped SessionView session, @JsonUnwrapped Counts counts, RecordView myRecord) {}

    /** 考勤记录的共用响应字段。 */
    record RecordView(String id, String userId, String sessionId, RecordStatus status, OffsetDateTime checkInAt) {}

    /** 个人历史附带场次信息和取消标记。 */
    record HistoryItem(@JsonUnwrapped RecordView record, String sessionTitle, OffsetDateTime sessionStartAt,
                       SessionStatus sessionStatus) {}

    /** 本人或管理员可读取的请假登记。 */
    record LeaveView(String id, String userId, LocalDate leaveDate, String reason, OffsetDateTime createdAt) {}

    /** 区分首次登记和同理由重试的响应状态。 */
    record LeaveResult(LeaveView leave, boolean created) {}

    /** 公共分页信封内的数据。 */
    record Page<T>(List<T> items, long page, int pageSize, long total, long totalPages) {}
}
