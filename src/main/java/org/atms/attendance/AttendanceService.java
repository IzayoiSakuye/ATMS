package org.atms.attendance;

import static org.atms.attendance.AttendanceData.now;
import static org.atms.attendance.AttendanceInput.date;
import static org.atms.attendance.AttendanceInput.participantIds;
import static org.atms.attendance.AttendanceInput.range;
import static org.atms.attendance.AttendanceInput.status;
import static org.atms.attendance.AttendanceInput.text;
import static org.atms.attendance.AttendanceInput.time;
import static org.atms.auth.AuthError.ATTENDANCE_ALREADY_RECORDED;
import static org.atms.auth.AuthError.FORBIDDEN;
import static org.atms.auth.AuthError.INVALID_ATTENDANCE_TIME;
import static org.atms.auth.AuthError.INVALID_REQUEST;
import static org.atms.auth.AuthError.INVALID_STATE_TRANSITION;
import static org.atms.auth.AuthError.LEAVE_ALREADY_REQUESTED;
import static org.atms.auth.AuthError.NOT_PARTICIPANT;
import static org.atms.auth.AuthError.RECORD_NOT_FOUND;
import static org.atms.auth.AuthError.SESSION_CANCELLED;
import static org.atms.auth.AuthError.SESSION_CLOSED;
import static org.atms.auth.AuthError.SESSION_NOT_FOUND;
import static org.atms.auth.AuthError.SESSION_NOT_STARTED;
import static org.atms.auth.AuthError.USER_NOT_FOUND;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import org.atms.attendance.AttendanceData.CreatedSession;
import org.atms.attendance.AttendanceData.Entry;
import org.atms.attendance.AttendanceData.HistoryItem;
import org.atms.attendance.AttendanceData.LeaveResult;
import org.atms.attendance.AttendanceData.LeaveView;
import org.atms.attendance.AttendanceData.ListedSession;
import org.atms.attendance.AttendanceData.Page;
import org.atms.attendance.AttendanceData.RecordStatus;
import org.atms.attendance.AttendanceData.RecordView;
import org.atms.attendance.AttendanceData.SessionSnapshot;
import org.atms.attendance.AttendanceData.SessionDetails;
import org.atms.attendance.AttendanceData.SessionStatus;
import org.atms.attendance.AttendanceData.SessionView;
import org.atms.attendance.AttendanceInput.Correction;
import org.atms.attendance.AttendanceInput.Creation;
import org.atms.attendance.AttendanceInput.DateRange;
import org.atms.attendance.AttendanceInput.LeaveRequest;
import org.atms.attendance.AttendanceInput.Pagination;
import org.atms.auth.AuthService.Session;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 执行考勤权限、业务状态和事务规则。 */
@Service
class AttendanceService {
    private final AttendanceRepository repository;
    private final AttendanceClosing closing;

    /**
     * @param repository 持久化考勤场次、请假和记录
     * @param closing 手动与自动结案共用的规则
     */
    AttendanceService(AttendanceRepository repository, AttendanceClosing closing) {
        this.repository = repository;
        this.closing = closing;
    }

    /**
     * 创建场次并在同一事务内固定应参加的用户。
     *
     * @param actor 当前管理员的认证主体
     * @param request 场次资料和可选名单
     * @return 新场次及其应参加人数
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    CreatedSession create(Session actor, Creation request) {
        requireAdministrator(actor);
        String title = text(request.title(), 128, true);
        String description = text(request.description(), 512, false);
        LocalDateTime start = time(request.startAt());
        LocalDateTime late = time(request.lateAt());
        LocalDateTime end = time(request.endAt());
        if (start == null || end == null) {
            throw INVALID_REQUEST.failure();
        }
        if (!start.isBefore(end) || (late != null && (late.isBefore(start) || !late.isBefore(end)))) {
            throw INVALID_ATTENDANCE_TIME.failure();
        }

        Set<Long> selected = participantIds(request.participantUserIds());
        List<Long> participants = repository.activeParticipants(selected);
        if (selected != null && participants.size() != selected.size()) {
            throw USER_NOT_FOUND.failure();
        }
        LocalDateTime now = now();
        if (!now.isBefore(end)) {
            throw INVALID_ATTENDANCE_TIME.failure();
        }
        SessionStatus initial = now.isBefore(start) ? SessionStatus.SCHEDULED : SessionStatus.ACTIVE;
        var draft = new SessionSnapshot(0, title, description, actor.userId(), start, late, end, null, initial);
        long sessionId = repository.insertSession(draft, participants);
        var saved = new SessionSnapshot(sessionId, title, description, actor.userId(), start, late, end, null, initial);
        return new CreatedSession(saved.view(now), participants.size());
    }

    /**
     * 查询当前用户可见的场次和本人结果。
     *
     * @param actor 当前认证主体
     * @param start 上海起始日期，含当日
     * @param end 上海终止日期，排除当日
     * @param filter 可选场次状态
     * @param pagination 分页参数
     * @return 可见场次的分页
     */
    Page<ListedSession> sessions(Session actor, String start, String end, String filter,
                                 Pagination pagination) {
        LocalDateTime now = now();
        DateRange range = range(start, end, now);
        SessionStatus status = status(SessionStatus.class, filter);
        if (status == null || status == SessionStatus.CLOSED) {
            closing.finishExpired(range, actor.isAdministrator() ? null : actor.userId(), now);
        }
        return repository.sessions(actor.userId(), actor.isAdministrator(), range, status, pagination, now);
    }

    /**
     * 返回可见场次的实时汇总和本人结果。
     *
     * @param actor 当前认证主体
     * @param id 场次主键
     * @return 场次详情
     */
    SessionDetails details(Session actor, long id) {
        SessionSnapshot session = session(id, false);
        if (!actor.isAdministrator()) {
            participant(id, actor.userId());
        }
        LocalDateTime now = now();
        closing.finishExpired(session, now);
        return repository.details(id, actor.userId(), now);
    }

    /**
     * 使用服务端时间签到，在同一场次锁下处理时效及重复请求。
     *
     * @param actor 当前认证主体，提供参与者 ID
     * @param id 场次主键
     * @return 本人的首次有效签到记录
     */
    @Transactional
    RecordView checkIn(Session actor, long id) {
        SessionSnapshot session = session(id, true);
        Entry participant = participant(id, actor.userId());
        LocalDateTime now = now();
        SessionStatus status = session.statusAt(now);
        if (status == SessionStatus.CANCELLED) {
            throw SESSION_CANCELLED.failure();
        }
        if (participant.checkInAt() != null) {
            return participant.view();
        }
        if (status == SessionStatus.SCHEDULED) {
            throw SESSION_NOT_STARTED.failure();
        }
        if (status == SessionStatus.CLOSED) {
            throw SESSION_CLOSED.failure();
        }
        if (participant.status() != RecordStatus.PENDING) {
            throw ATTENDANCE_ALREADY_RECORDED.failure();
        }
        RecordStatus result = session.checkInStatus(now);
        repository.updateEntry(participant.id(), result, now);
        return new Entry(participant.id(), actor.userId(), id, result, now).view();
    }

    /**
     * 登记本人同日唯一的请假，相同理由重试返回原记录。
     *
     * @param actor 当前认证主体，提供登记所属人
     * @param request 上海业务日期和理由
     * @return 登记及其是否首次创建
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    LeaveResult requestLeave(Session actor, LeaveRequest request) {
        LocalDate date = date(request.leaveDate(), INVALID_REQUEST);
        String reason = text(request.reason(), 512, true);
        long userId = actor.userId();
        try {
            repository.insertLeave(userId, date, reason, now());
        } catch (DuplicateKeyException ex) {
            LeaveView existing = repository.leave(userId, date);
            if (!existing.reason().equals(reason)) {
                throw LEAVE_ALREADY_REQUESTED.failure();
            }
            return new LeaveResult(existing, false);
        }
        return new LeaveResult(repository.leave(userId, date), true);
    }

    /**
     * 查询自己或管理员获准访问的请假登记。
     *
     * @param actor 当前认证主体
     * @param userId 请假所属账号
     * @param start 上海起始日期，含当日
     * @param end 上海终止日期，排除当日
     * @param pagination 分页参数
     * @return 包含理由的请假分页
     */
    Page<LeaveView> leaves(Session actor, long userId, String start, String end,
                           Pagination pagination) {
        requireUserAccess(actor, userId);
        return repository.leaves(userId, range(start, end, now()), pagination);
    }

    /**
     * 管理员查询固定参与名单及其考勤结果。
     *
     * @param actor 当前认证主体
     * @param id 场次主键
     * @param filter 可选考勤状态
     * @param pagination 分页参数
     * @return 场次明细分页
     */
    Page<RecordView> records(Session actor, long id, String filter, Pagination pagination) {
        requireAdministrator(actor);
        RecordStatus status = status(RecordStatus.class, filter);
        closing.finishExpired(session(id, false), now());
        return repository.sessionRecords(id, status, pagination);
    }

    /**
     * 按场次开始日期查询授权用户的历史考勤。
     *
     * @param actor 当前认证主体
     * @param userId 记录所属账号
     * @param start 上海起始日期，含当日
     * @param end 上海终止日期，排除当日
     * @param filter 可选考勤状态
     * @param pagination 分页参数
     * @return 保留取消标记的历史分页
     */
    Page<HistoryItem> history(Session actor, long userId, String start, String end,
                              String filter, Pagination pagination) {
        requireUserAccess(actor, userId);
        LocalDateTime now = now();
        DateRange range = range(start, end, now);
        RecordStatus status = status(RecordStatus.class, filter);
        closing.finishExpired(range, userId, now);
        return repository.history(userId, range, status, pagination, now);
    }

    /**
     * 管理员结束已开始的场次，允许重复关闭及截止后补结。
     *
     * @param actor 当前管理员的认证主体
     * @param id 场次主键
     * @return 已结案的场次
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    SessionView close(Session actor, long id) {
        requireAdministrator(actor);
        SessionSnapshot session = session(id, true);
        LocalDateTime now = now();
        if (session.storedStatus() == SessionStatus.CLOSED) {
            return session.view(now);
        }
        switch (session.statusAt(now)) {
            case CANCELLED -> throw SESSION_CANCELLED.failure();
            case SCHEDULED -> throw SESSION_NOT_STARTED.failure();
            default -> closing.settleLocked(session, now);
        }
        return session(id, false).view(now);
    }

    /**
     * 管理员取消未截止的场次并保留已有记录。
     *
     * @param actor 当前管理员的认证主体
     * @param id 场次主键
     * @return 已取消的场次
     */
    @Transactional
    SessionView cancel(Session actor, long id) {
        requireAdministrator(actor);
        SessionSnapshot session = session(id, true);
        LocalDateTime now = now();
        return switch (session.statusAt(now)) {
            case CANCELLED -> session.view(now);
            case CLOSED -> throw SESSION_CLOSED.failure();
            case SCHEDULED, ACTIVE -> {
                repository.cancelSession(id);
                yield session(id, false).view(now);
            }
        };
    }

    /**
     * 在场次锁及同一事务下修正结果并追加审计记录。
     *
     * @param actor 当前管理员的认证主体
     * @param id 考勤记录主键
     * @param request 修正后的状态、签到时间和理由
     * @return 修正后的考勤记录
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    RecordView correct(Session actor, long id, Correction request) {
        requireAdministrator(actor);
        String reason = text(request.reason(), 512, true);
        RecordStatus result = status(RecordStatus.class, request.status());
        if (result == null) {
            throw INVALID_REQUEST.failure();
        }
        LocalDateTime checkInAt = time(request.checkInAt());
        Entry record = repository.entry(id).orElseThrow(RECORD_NOT_FOUND::failure);
        SessionSnapshot session = session(record.sessionId(), true);
        LocalDateTime now = now();
        if (session.storedStatus() == SessionStatus.CANCELLED) {
            throw SESSION_CANCELLED.failure();
        }
        if (closing.hasExpired(session, now)) {
            closing.settleLocked(session, now);
            session = session(record.sessionId(), false);
        }
        validateCorrection(session, result, checkInAt, now);
        repository.updateEntry(id, result, checkInAt);
        repository.auditCorrection(id, actor.userId(), now, reason);
        return new Entry(id, record.userId(), record.sessionId(), result, checkInAt).view();
    }

    /**
     * 校验修正结果是否符合该场次的有效状态与实际时间窗口。
     *
     * @param session 持锁且已处理截止状态的场次
     * @param status 修正后的记录状态
     * @param checkInAt 修正时提交的 UTC 签到时间
     * @param now 服务端 UTC 时间
     */
    private void validateCorrection(SessionSnapshot session, RecordStatus status, LocalDateTime checkInAt, LocalDateTime now) {
        switch (status) {
            case PENDING -> throw INVALID_STATE_TRANSITION.failure();
            case ABSENT, LEAVE -> {
                if (session.storedStatus() != SessionStatus.CLOSED) {
                    throw INVALID_STATE_TRANSITION.failure();
                }
                if (checkInAt != null) {
                    throw INVALID_ATTENDANCE_TIME.failure();
                }
            }
            case PRESENT, LATE -> {
                LocalDateTime cutoff = session.closedAt() == null ? session.endAt() : session.closedAt();
                if (checkInAt == null || checkInAt.isBefore(session.startAt()) || !checkInAt.isBefore(cutoff)
                        || checkInAt.isAfter(now) || session.checkInStatus(checkInAt) != status) {
                    throw INVALID_ATTENDANCE_TIME.failure();
                }
            }
        }
    }

    /**
     * 校验管理员操作权限。
     *
     * @param actor 由 JWT 守卫建立的当前身份和角色
     */
    private void requireAdministrator(Session actor) {
        if (!actor.isAdministrator()) {
            throw FORBIDDEN.failure();
        }
    }

    /**
     * 先验证个人数据访问权限，再检查目标用户是否存在。
     *
     * @param actor 当前认证主体
     * @param id 历史或请假所属用户主键
     */
    private void requireUserAccess(Session actor, long id) {
        if (actor.userId() != id && !actor.isAdministrator()) {
            throw FORBIDDEN.failure();
        }
        if (!repository.userExists(id)) {
            throw USER_NOT_FOUND.failure();
        }
    }

    /**
     * 读取场次，并按需要锁定状态写入。
     *
     * @param id 场次主键
     * @param lock 是否取得场次写锁
     * @return 请求涉及的场次快照
     */
    private SessionSnapshot session(long id, boolean lock) {
        return repository.session(id, lock).orElseThrow(SESSION_NOT_FOUND::failure);
    }

    /**
     * 检查该用户是否在固定名单中。
     *
     * @param id 场次主键
     * @param userId 当前用户主键
     * @return 该用户在场次中的记录
     */
    private Entry participant(long id, long userId) {
        return repository.participation(id, userId).orElseThrow(NOT_PARTICIPANT::failure);
    }

}
