package org.atms.oj;

import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.now;

import java.time.LocalDate;
import java.util.List;

import org.atms.auth.AuthError;
import org.atms.auth.AuthService.Session;
import org.atms.oj.OjAccountRepository.Member;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjReportData.Daily;
import org.atms.oj.OjReportData.DailyInput;
import org.atms.oj.OjReportData.ReportAccount;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 验证本人填报以及账号和日报的一致写入。 */
@Service
class OjReportService {
    private final OjAccountRepository accounts;
    private final OjReportRepository reports;

    /** 复用 OJ 成员状态查询。 */
    OjReportService(OjAccountRepository accounts, OjReportRepository reports) {
        this.accounts = accounts;
        this.reports = reports;
    }

    /** 查询本人的已保存在库中的日报，V3 派生与覆盖边界使用同一读取快照。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<Daily> daily(Session actor, Platform platform, Long accountId, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        return reports.daily(actor.userId(), platform, accountId, from, to);
    }

    /** 按账号和自然日覆盖本人的日报，首次手填可同时创建账号。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    Daily saveDaily(Session actor, DailyInput input) {
        LocalDate date = input.statisticDate() == null ? businessDate(now()) : input.statisticDate();
        if (date.getYear() < 1000 || date.isAfter(businessDate(now()))
                || input.dailySubmissions() == null || input.dailySolved() == null
                || input.dailySolved() < 0 || input.dailySolved() > input.dailySubmissions()) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        ReportAccount account = reportAccount(actor, input.platform(), input.ojUsername());
        reports.saveDaily(account.id(), date, input.dailySubmissions(), input.dailySolved(), input.rating(), now());
        return reports.daily(actor.userId(), account.platform(), account.id(), date, date).getFirst();
    }

    /** 仅解析本人成员的当前填写账号，历史绑定保持原归属。 */
    private ReportAccount reportAccount(Session actor, String platformValue, String usernameValue) {
        Platform platform = OjInput.reportPlatform(platformValue);
        String username = OjInput.identifier(usernameValue);
        ReportAccount account = reports.lockVerified(actor.userId(), platform, username)
                .orElseGet(() -> reports.lockOrCreateManual(actor.userId(), platform, username, now()));
        requireActive(actor);
        return account;
    }

    /** 写入前复查成员仍为 ACTIVE，并在事务内保持该状态。 */
    private void requireActive(Session actor) {
        if (!accounts.member(actor.userId(), true).map(Member::active).orElse(false)) {
            throw AuthError.ACCOUNT_INACTIVE.failure();
        }
    }
}
