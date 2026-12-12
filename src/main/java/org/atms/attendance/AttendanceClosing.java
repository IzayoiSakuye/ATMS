package org.atms.attendance;

import static org.atms.attendance.AttendanceData.SHANGHAI;
import static org.atms.attendance.AttendanceData.now;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.atms.attendance.AttendanceData.SessionSnapshot;
import org.atms.attendance.AttendanceData.SessionStatus;
import org.atms.attendance.AttendanceInput.DateRange;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 使用相同规则执行自动、查询补结及手动结案。 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class AttendanceClosing {
    private static final Logger LOG = LoggerFactory.getLogger(AttendanceClosing.class);

    private final AttendanceRepository repository;
    private final TransactionTemplate transactions;

    /**
     * @param repository 场次及结果的数据访问组件
     * @param transactionManager 用于让每个自动结案独立提交的事务管理器
     */
    AttendanceClosing(AttendanceRepository repository, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** 定期补结截止场次，每次写入时重新验状态。 */
    @Scheduled(fixedDelay = 1000)
    void closeDueSessions() {
        LocalDateTime time = now();
        for (long id : repository.dueSessions(time)) {
            try {
                finishExpired(id, time);
            } catch (RuntimeException ex) {
                LOG.error("Attendance auto-close failed for session {} with {}", id, ex.getClass().getSimpleName());
            }
        }
    }

    /**
     * 读取列表前结案当前范围内已截止的场次。
     *
     * @param time 本次查询的 UTC 时间
     * @param range 按业务日期限定候选场次
     * @param participantId 限制为某用户参与的场次，全队范围时为空
     */
    void finishExpired(DateRange range, Long participantId, LocalDateTime time) {
        for (long id : repository.dueSessions(time, range, participantId)) {
            finishExpired(id, time);
        }
    }

    /**
     * 单场查询按需补结已过期且仍处于开放状态的场次。
     *
     * @param session 已验证可访问的场次快照
     * @param time 本次查询的 UTC 时间
     */
    void finishExpired(SessionSnapshot session, LocalDateTime time) {
        if (hasExpired(session, time)) {
            finishExpired(session.id(), time);
        }
    }

    /**
     * 结案时间取手动关闭时间与签到截止时间的较早值。
     *
     * @param session 已由调用方加写锁的场次
     * @param time 允许结案的服务端 UTC 时间
     */
    void settleLocked(SessionSnapshot session, LocalDateTime time) {
        LocalDateTime cutoff = time.isBefore(session.endAt()) ? time : session.endAt();
        LocalDate businessDate = session.startAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(SHANGHAI).toLocalDate();
        repository.closeSession(session.id(), businessDate, cutoff);
    }

    /**
     * 判断是否到期且仍需生成缺勤和请假结果。
     *
     * @param session 待检查的场次快照
     * @param time 用于比较截止时间的 UTC 时间
     * @return 开放场次已到签到截止时间时为 true
     */
    boolean hasExpired(SessionSnapshot session, LocalDateTime time) {
        return session.storedStatus() != SessionStatus.CLOSED && session.storedStatus() != SessionStatus.CANCELLED
                && !time.isBefore(session.endAt());
    }

    /**
     * 在锁内重读场次，允许多个请求和实例重复尝试自动结案。
     *
     * @param id 候选场次主键
     * @param time 用于选择过期场次的 UTC 时间
     */
    private void finishExpired(long id, LocalDateTime time) {
        transactions.executeWithoutResult(transaction -> repository.session(id, true)
                .filter(session -> hasExpired(session, time))
                .ifPresent(session -> settleLocked(session, time)));
    }
}
