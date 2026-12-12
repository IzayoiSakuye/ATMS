package org.atms.attendance;

import static org.atms.attendance.AttendanceData.apiTime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.atms.attendance.AttendanceData.Counts;
import org.atms.attendance.AttendanceData.Entry;
import org.atms.attendance.AttendanceData.HistoryItem;
import org.atms.attendance.AttendanceData.LeaveView;
import org.atms.attendance.AttendanceData.ListedSession;
import org.atms.attendance.AttendanceData.Page;
import org.atms.attendance.AttendanceData.RecordStatus;
import org.atms.attendance.AttendanceData.RecordView;
import org.atms.attendance.AttendanceData.SessionSnapshot;
import org.atms.attendance.AttendanceData.SessionDetails;
import org.atms.attendance.AttendanceData.SessionStatus;
import org.atms.attendance.AttendanceInput.DateRange;
import org.atms.attendance.AttendanceInput.Pagination;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** 访问考勤表和定名单所需的用户资料。 */
@Repository
class AttendanceRepository {
    private static final String OPEN_SESSION = "s.status IN ('SCHEDULED', 'ACTIVE')";
    private static final String START_RANGE = "s.start_at >= ? AND s.start_at < ?";
    private static final String EFFECTIVE_STATUS = """
            CASE
                WHEN s.status IN ('CLOSED', 'CANCELLED') THEN s.status
                WHEN s.start_at > ? THEN 'SCHEDULED'
                WHEN s.end_at > ? THEN 'ACTIVE'
                ELSE 'CLOSED'
            END
            """;

    private final JdbcTemplate jdbc;

    /**
     * @param jdbc 与 Auth 共用的数据库访问模板
     */
    AttendanceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 固定创建场次时的有效参与人。
     *
     * @param selected 显式选择的 ID，为空引用时使用所有启用队员
     * @return 当前事务锁定的可用账号 ID
     */
    List<Long> activeParticipants(Set<Long> selected) {
        if (selected == null) {
            return jdbc.queryForList("""
                    SELECT id FROM `user` WHERE status = 'ACTIVE' AND role = 'MEMBER' ORDER BY id FOR SHARE
                    """, Long.class);
        }
        String placeholders = String.join(", ", Collections.nCopies(selected.size(), "?"));
        return jdbc.queryForList("SELECT id FROM `user` WHERE status = 'ACTIVE' AND id IN (" + placeholders
                + ") ORDER BY id FOR SHARE", Long.class, selected.toArray());
    }

    /**
     * 插入考勤场次及固定名单，二者使用调用方的同一事务。
     *
     * @param session 已校验的场次资料和初始状态
     * @param participants 固定名单中的用户 ID
     * @return 数据库分配的场次主键
     */
    long insertSession(SessionSnapshot session, List<Long> participants) {
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO attendance_session (title, description, created_by, start_at, late_at, end_at, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, session.title());
            statement.setString(2, session.description());
            statement.setLong(3, session.createdBy());
            statement.setObject(4, session.startAt());
            statement.setObject(5, session.lateAt());
            statement.setObject(6, session.endAt());
            statement.setString(7, session.storedStatus().name());
            return statement;
        }, key);
        long id = Objects.requireNonNull(key.getKey()).longValue();
        List<Object[]> roster = participants.stream().map(userId -> new Object[]{userId, id}).toList();
        jdbc.batchUpdate("""
                INSERT INTO attendance_records (user_id, session_id, status) VALUES (?, ?, 'PENDING')
                """, roster);
        return id;
    }

    /**
     * 读取场次，可以在业务事务中先取得该场次的写锁。
     *
     * @param id 场次主键
     * @param lock 是否持有场次行锁直到事务结束
     * @return 存在时返回场次快照
     */
    Optional<SessionSnapshot> session(long id, boolean lock) {
        return jdbc.query("SELECT s.* FROM attendance_session s WHERE s.id = ?" + (lock ? " FOR UPDATE" : ""),
                this::readSession, id).stream().findFirst();
    }

    /**
     * 取得固定名单中某一用户的考勤记录。
     *
     * @param sessionId 场次主键
     * @param userId 已认证账号的主键
     * @return 缺少记录表示该用户未被纳入名单
     */
    Optional<Entry> participation(long sessionId, long userId) {
        return jdbc.query("SELECT * FROM attendance_records WHERE session_id = ? AND user_id = ?",
                this::readEntry, sessionId, userId).stream().findFirst();
    }

    /**
     * 取得用于修正的考勤记录及其所属场次。
     *
     * @param id 记录主键
     * @return 存在时返回对应的记录快照
     */
    Optional<Entry> entry(long id) {
        return jdbc.query("SELECT * FROM attendance_records WHERE id = ?", this::readEntry, id)
                .stream().findFirst();
    }

    /**
     * 写入签到结果。调用方须持有场次锁。
     *
     * @param id 待更新的记录主键
     * @param status 新考勤状态
     * @param checkInAt UTC 签到时间，未签到时为空
     */
    void updateEntry(long id, RecordStatus status, LocalDateTime checkInAt) {
        jdbc.update("UPDATE attendance_records SET status = ?, check_in_at = ? WHERE id = ?",
                status.name(), checkInAt, id);
    }

    /**
     * 同时写入修正结果和最近一次修正信息。调用方须持有场次锁。
     *
     * @param recordId 被修正的记录主键
     * @param status 修正后的考勤状态
     * @param checkInAt UTC 签到时间，未签到时为空
     * @param operatorId 当前管理员账号主键
     * @param correctedAt 服务端 UTC 时间
     * @param reason 请求提供的修正理由
     */
    void correctEntry(long recordId, RecordStatus status, LocalDateTime checkInAt, long operatorId,
                      LocalDateTime correctedAt, String reason) {
        jdbc.update("""
                UPDATE attendance_records
                SET status = ?, check_in_at = ?, corrected_by = ?, corrected_at = ?, correction_reason = ?
                WHERE id = ?
                """, status.name(), checkInAt, operatorId, correctedAt, reason, recordId);
    }

    /**
     * 持久化已取消场次的终态。调用方须持有场次锁。
     *
     * @param id 场次主键
     */
    void cancelSession(long id) {
        jdbc.update("UPDATE attendance_session SET status = 'CANCELLED' WHERE id = ?", id);
    }

    /**
     * 将未签到者归为请假或缺勤，并原子持久化结案时间。
     *
     * @param id 已锁定的场次主键
     * @param businessDate 场次开始时间所在的上海自然日
     * @param cutoff UTC 结案时间，只有严格早于该时间的登记有效
     */
    void closeSession(long id, LocalDate businessDate, LocalDateTime cutoff) {
        jdbc.update("""
                UPDATE attendance_records r
                LEFT JOIN attendance_leave l
                    ON l.user_id = r.user_id AND l.leave_date = ? AND l.created_at < ?
                SET r.status = CASE WHEN l.id IS NULL THEN 'ABSENT' ELSE 'LEAVE' END
                WHERE r.session_id = ? AND r.status = 'PENDING'
                """, businessDate, cutoff, id);
        jdbc.update("UPDATE attendance_session SET status = 'CLOSED', closed_at = ? WHERE id = ?", cutoff, id);
    }

    /**
     * 查找后台任务的一批到期场次，较早截止的优先。
     *
     * @param now 服务端 UTC 时间
     * @return 至多一百个尚未结案的场次主键
     */
    List<Long> dueSessions(LocalDateTime now) {
        return jdbc.queryForList("SELECT s.id FROM attendance_session s WHERE " + OPEN_SESSION
                + " AND s.start_at < ? AND s.end_at <= ? ORDER BY s.end_at, s.id LIMIT 100", Long.class, now, now);
    }

    /**
     * 查找列表范围内已到期、尚待结案的可见场次。
     *
     * @param now 本次请求的 UTC 时间
     * @param range 场次开始时间的业务日期区间
     * @param participantId 限制为某个参与者的场次，管理员看全队时为空
     * @return 需要结案的场次主键
     */
    List<Long> dueSessions(LocalDateTime now, DateRange range, Long participantId) {
        String sql = "SELECT s.id FROM attendance_session s WHERE " + OPEN_SESSION
                + " AND s.end_at <= ? AND " + START_RANGE;
        if (participantId == null) {
            return jdbc.queryForList(sql, Long.class, now, range.utcStart(), range.utcEnd());
        }
        return jdbc.queryForList(sql + """
                 AND EXISTS (SELECT 1 FROM attendance_records r WHERE r.session_id = s.id AND r.user_id = ?)
                """, Long.class, now, range.utcStart(), range.utcEnd(), participantId);
    }

    /**
     * 分页查询场次，每个场次只附当前用户的记录。
     *
     * @param userId 当前用户主键
     * @param administrator 是否查看所有场次
     * @param range 按上海日期换算的场次开始区间
     * @param status 可选的当前场次状态条件
     * @param pagination 页码和页大小
     * @param now 本次查询判断场次状态的 UTC 时间
     * @return 按场次开始时间降序排列的分页
     */
    @Transactional(readOnly = true)
    Page<ListedSession> sessions(long userId, boolean administrator, DateRange range, SessionStatus status,
                                 Pagination pagination, LocalDateTime now) {
        String from = """
                 FROM attendance_session s
                 LEFT JOIN attendance_records r ON r.session_id = s.id AND r.user_id = ?
                 WHERE
                """ + START_RANGE;
        var args = new ArrayList<Object>(List.of(userId, range.utcStart(), range.utcEnd()));
        if (!administrator) {
            from += " AND r.id IS NOT NULL";
        }
        if (status != null) {
            from += " AND (" + EFFECTIVE_STATUS + ") = ?";
            args.add(now);
            args.add(now);
            args.add(status.name());
        }
        return page("s.*, r.id AS my_id, r.status AS my_status, r.check_in_at AS my_check_in_at", from,
                "s.start_at DESC, s.id DESC", pagination, (row, index) -> {
                    SessionSnapshot session = readSession(row, index);
                    String recordId = row.getString("my_id");
                    RecordView mine = recordId == null ? null : new RecordView(recordId, Long.toString(userId),
                            Long.toString(session.id()), RecordStatus.valueOf(row.getString("my_status")),
                            apiTime(row.getObject("my_check_in_at", LocalDateTime.class)));
                    return new ListedSession(session.view(now), mine);
                }, args);
    }

    /**
     * 在同一快照内读取场次、实时汇总和当前用户的记录。
     *
     * @param id 已通过访问校验的场次主键
     * @param userId 当前用户主键
     * @param now 本次请求判断状态的 UTC 时间
     * @return 场次详情
     */
    @Transactional(readOnly = true)
    SessionDetails details(long id, long userId, LocalDateTime now) {
        SessionSnapshot session = session(id, false).orElseThrow();
        Counts counts = jdbc.queryForObject("""
                SELECT COUNT(*), COUNT(CASE WHEN status = 'PRESENT' THEN 1 END),
                       COUNT(CASE WHEN status = 'LATE' THEN 1 END),
                       COUNT(CASE WHEN status = 'ABSENT' THEN 1 END),
                       COUNT(CASE WHEN status = 'LEAVE' THEN 1 END)
                FROM attendance_records WHERE session_id = ?
                """, (row, index) -> new Counts(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4),
                row.getLong(5)), id);
        return new SessionDetails(session.view(now), counts, participation(id, userId).map(Entry::view).orElse(null));
    }

    /**
     * 分页查询指定场次的参与名单和结果。
     *
     * @param id 已通过访问校验的场次主键
     * @param status 可选的考勤状态
     * @param pagination 页码和页大小
     * @return 按记录 ID 排列的场次明细
     */
    @Transactional(readOnly = true)
    Page<RecordView> sessionRecords(long id, RecordStatus status, Pagination pagination) {
        var args = new ArrayList<Object>(List.of(id));
        String from = " FROM attendance_records r WHERE r.session_id = ?" + recordStatus(status, args);
        return page("r.*", from, "r.id", pagination, (row, index) -> readEntry(row, index).view(), args);
    }

    /**
     * 分页查询个人历史，保留取消场次状态。
     *
     * @param userId 历史所属账号主键
     * @param range 场次开始时间的业务日期区间
     * @param status 可选的考勤状态
     * @param pagination 页码和页大小
     * @param now 本次请求判断场次状态的 UTC 时间
     * @return 按场次开始时间降序排列的历史
     */
    @Transactional(readOnly = true)
    Page<HistoryItem> history(long userId, DateRange range, RecordStatus status, Pagination pagination,
                              LocalDateTime now) {
        var args = new ArrayList<Object>(List.of(userId, range.utcStart(), range.utcEnd()));
        String from = """
                 FROM attendance_records r JOIN attendance_session s ON s.id = r.session_id
                 WHERE r.user_id = ? AND
                """ + START_RANGE + recordStatus(status, args);
        String projection = """
                r.*, s.title AS session_title, s.start_at, s.end_at, s.status AS session_status
                """;
        return page(projection, from, "s.start_at DESC, r.id DESC", pagination, (row, index) -> {
            LocalDateTime startAt = row.getObject("start_at", LocalDateTime.class);
            LocalDateTime endAt = row.getObject("end_at", LocalDateTime.class);
            SessionStatus state = SessionStatus.valueOf(row.getString("session_status"));
            return new HistoryItem(readEntry(row, index).view(), row.getString("session_title"),
                    apiTime(startAt), state.at(startAt, endAt, now));
        }, args);
    }

    /**
     * 检查即将查询的个人历史所属账号是否存在。
     *
     * @param id 历史或请假查询的目标账号主键
     * @return 用户表中存在该主键时为 true
     */
    boolean userExists(long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM `user` WHERE id = ?)", Boolean.class, id));
    }

    /**
     * 创建按日请假，数据库唯一键负责串行化同日登记。
     *
     * @param userId 已认证账号的主键
     * @param date 以上海自然日表示的请假日期
     * @param reason 请假理由
     * @param now 服务端 UTC 登记时间
     */
    void insertLeave(long userId, LocalDate date, String reason, LocalDateTime now) {
        jdbc.update("INSERT INTO attendance_leave (user_id, leave_date, reason, created_at) VALUES (?, ?, ?, ?)",
                userId, date, reason, now);
    }

    /**
     * 读取已登记的按日请假。
     *
     * @param userId 本人账号主键
     * @param date 登记或重试的业务日期
     * @return 该用户和日期对应的唯一登记
     */
    LeaveView leave(long userId, LocalDate date) {
        return jdbc.queryForObject("SELECT * FROM attendance_leave WHERE user_id = ? AND leave_date = ?",
                this::readLeave, userId, date);
    }

    /**
     * 分页列出授权用户的请假理由。
     *
     * @param userId 已通过权限校验的目标账号主键
     * @param range 上海请假日期区间
     * @param pagination 页码和页大小
     * @return 按请假日期降序排列的登记记录
     */
    @Transactional(readOnly = true)
    Page<LeaveView> leaves(long userId, DateRange range, Pagination pagination) {
        return page("l.*", " FROM attendance_leave l WHERE l.user_id = ? AND l.leave_date >= ? AND l.leave_date < ?",
                "l.leave_date DESC, l.id DESC", pagination, this::readLeave,
                List.of(userId, range.start(), range.end()));
    }

    /**
     * 将可选考勤状态附加到记录的 SQL 条件。
     *
     * @param status 用于比较的状态，未筛选时为空
     * @param args 状态参数追加到的查询参数列表
     * @return 使用绑定值的 SQL 片段
     */
    private String recordStatus(RecordStatus status, List<Object> args) {
        if (status == null) {
            return "";
        }
        args.add(status.name());
        return " AND r.status = ?";
    }

    /**
     * 用相同筛选条件读取总数和稳定排序的页面。
     *
     * @param <T> 页面元素类型
     * @param projection 代码定义的字段列表
     * @param from 代码定义的表和条件片段
     * @param order 代码定义的排序字段
     * @param pagination 已校验的分页参数
     * @param mapper 结果行转换方式
     * @param args 筛选条件的绑定值
     * @return 构造好的分页结果
     */
    private <T> Page<T> page(String projection, String from, String order, Pagination pagination,
                             RowMapper<T> mapper, List<Object> args) {
        long total = Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*)" + from, Long.class, args.toArray()));
        if (pagination.page() > Math.ceilDiv(total, pagination.size())) {
            return pagination.result(List.of(), total);
        }
        var pageArgs = new ArrayList<>(args);
        pageArgs.add(pagination.size());
        pageArgs.add(pagination.offset());
        List<T> rows = jdbc.query("SELECT " + projection + from + " ORDER BY " + order + " LIMIT ? OFFSET ?",
                mapper, pageArgs.toArray());
        return pagination.result(rows, total);
    }

    /**
     * @param row 当前场次结果行
     * @param index JDBC 行序号
     * @return 含必要状态与时间的场次快照
     * @throws SQLException JDBC 字段读取失败
     */
    private SessionSnapshot readSession(ResultSet row, int index) throws SQLException {
        return new SessionSnapshot(row.getLong("id"), row.getString("title"), row.getString("description"),
                row.getLong("created_by"), row.getObject("start_at", LocalDateTime.class),
                row.getObject("late_at", LocalDateTime.class), row.getObject("end_at", LocalDateTime.class),
                row.getObject("closed_at", LocalDateTime.class), SessionStatus.valueOf(row.getString("status")));
    }

    /**
     * @param row 当前考勤记录结果行
     * @param index JDBC 行序号
     * @return 考勤记录快照
     * @throws SQLException JDBC 字段读取失败
     */
    private Entry readEntry(ResultSet row, int index) throws SQLException {
        return new Entry(row.getLong("id"), row.getLong("user_id"), row.getLong("session_id"),
                RecordStatus.valueOf(row.getString("status")), row.getObject("check_in_at", LocalDateTime.class));
    }

    /**
     * @param row 当前请假结果行
     * @param index JDBC 行序号
     * @return 使用公共日期与 ID 格式的请假响应
     * @throws SQLException JDBC 字段读取失败
     */
    private LeaveView readLeave(ResultSet row, int index) throws SQLException {
        return new LeaveView(row.getString("id"), row.getString("user_id"), row.getObject("leave_date", LocalDate.class),
                row.getString("reason"), apiTime(row.getObject("created_at", LocalDateTime.class)));
    }
}
