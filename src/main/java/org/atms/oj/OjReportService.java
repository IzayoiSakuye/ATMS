package org.atms.oj;

import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.now;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.atms.auth.AuthError;
import org.atms.auth.AuthService.Session;
import org.atms.oj.OjAccountRepository.Member;
import org.atms.oj.OjData.Account;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjData.Queued;
import org.atms.oj.OjData.SyncStatus;
import org.atms.oj.OjReportData.Contest;
import org.atms.oj.OjReportData.ContestFields;
import org.atms.oj.OjReportData.Daily;
import org.atms.oj.OjReportData.DailyInput;
import org.atms.oj.OjReportData.RefreshInput;
import org.atms.oj.OjReportData.ReportAccount;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** 验证本人填报以及账号和日报的一致写入。 */
@Service
class OjReportService {
    private final OjAccountRepository accounts;
    private final OjReportRepository reports;
    private final OjService oj;
    private final JsonMapper json;

    /** 复用 OJ 成员状态查询。 */
    OjReportService(OjAccountRepository accounts, OjReportRepository reports, OjService oj, JsonMapper json) {
        this.accounts = accounts;
        this.reports = reports;
        this.oj = oj;
        this.json = json;
    }

    /** 查询本人的已保存在库中的日报，V3 派生与覆盖边界使用同一读取快照。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<Daily> daily(Session actor, Platform platform, Long accountId, LocalDate from, LocalDate to) {
        requireDateOrder(from, to);
        return reports.daily(actor.userId(), platform, accountId, from, to);
    }

    /** 按账号和自然日覆盖本人的日报，首次手填可同时创建账号。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    Daily saveDaily(Session actor, DailyInput input) {
        LocalDate today = businessDate(now());
        LocalDate date = input.statisticDate() == null ? today : input.statisticDate();
        if (date.getYear() < 1000 || date.isAfter(today)
                || input.dailySubmissions() == null || input.dailySolved() == null
                || input.dailySolved() < 0 || input.dailySolved() > input.dailySubmissions()) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        ReportAccount account = reportAccount(actor, input.platform(), input.ojUsername());
        reports.saveDaily(account.id(), date, input.dailySubmissions(), input.dailySolved(), input.rating(), now());
        return reports.daily(actor.userId(), account.platform(), account.id(), date, date).getFirst();
    }

    /** 在同一事务中入队并设置指定日期的刷新标记。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    Queued refresh(Session actor, RefreshInput input) {
        LocalDate date = input.statisticDate();
        LocalDateTime time = now();
        if (date == null || date.getYear() < 1000 || !date.isBefore(businessDate(time))) {
            throw AuthError.INVALID_DATE_RANGE.failure();
        }
        long accountId = OjInput.id(input.accountId());
        Account account = accounts.find(accountId, true)
                .filter(candidate -> candidate.userId() == actor.userId())
                .orElseThrow(OjError.OJ_ACCOUNT_NOT_FOUND::failure);
        if (account.unboundAt() != null) {
            throw OjError.ACCOUNT_UNBOUND.failure();
        }
        if (account.platform() != Platform.CODEFORCES) {
            throw OjError.INVALID_PLATFORM.failure();
        }
        requireActive(actor);
        if (account.status() == SyncStatus.PENDING || account.status() == SyncStatus.RUNNING) {
            if (reports.pendingRefresh(accountId).filter(request -> date.equals(request.date())).isPresent()) {
                return new Queued(Long.toString(accountId), account.status());
            }
            throw OjError.SYNC_IN_PROGRESS.failure();
        }
        oj.limitTriggers(actor.userId());
        if (!accounts.queue(accountId, null, time)) {
            throw OjError.SYNC_IN_PROGRESS.failure();
        }
        reports.requestRefresh(accountId, date, time);
        return new Queued(Long.toString(accountId), SyncStatus.PENDING);
    }

    /** 筛选本人的比赛补录。 */
    @Transactional(readOnly = true)
    List<Contest> contests(Session actor, Platform platform, Long accountId, LocalDate from, LocalDate to) {
        requireDateOrder(from, to);
        return reports.contests(actor.userId(), platform, accountId, from, to);
    }

    /** 新增比赛补录，账号由本人、平台及 OJ 用户名解析。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    Contest createContest(Session actor, ObjectNode input) {
        String platformValue = text(input.remove("platform"));
        String usernameValue = text(input.remove("oj_username"));
        ContestFields fields = contestFields(input);
        ReportAccount account = reportAccount(actor, platformValue, usernameValue);
        try {
            long reportId = reports.insertContest(account.id(), fields, now());
            return reports.contest(actor.userId(), reportId, false).orElseThrow(AuthError.INTERNAL_ERROR::failure);
        } catch (DuplicateKeyException duplicate) {
            throw OjError.CONTEST_ALREADY_REPORTED.failure();
        }
    }

    /** 更正本人比赛的部分字段，显式 null 可清除选填成绩。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    Contest patchContest(Session actor, long reportId, ObjectNode patch) {
        Contest current = reports.contest(actor.userId(), reportId, true)
                .orElseThrow(OjError.CONTEST_REPORT_NOT_FOUND::failure);
        requireActive(actor);
        ObjectNode merged = json.valueToTree(current.fields());
        merged.setAll(patch);
        ContestFields fields = contestFields(merged);
        if (fields.equals(current.fields())) {
            return current;
        }
        try {
            reports.updateContest(reportId, fields, now());
            return reports.contest(actor.userId(), reportId, false).orElseThrow(AuthError.INTERNAL_ERROR::failure);
        } catch (DuplicateKeyException duplicate) {
            throw OjError.CONTEST_ALREADY_REPORTED.failure();
        }
    }

    /** 校验并转换合并后的完整比赛信息。 */
    private ContestFields contestFields(ObjectNode input) {
        try {
            return OjReportInput.contest(json.treeToValue(input, ContestFields.class));
        } catch (JacksonException ex) {
            throw AuthError.INVALID_REQUEST.failure();
        }
    }

    /** 拒绝使用数字、对象或空值作为账号输入。 */
    private String text(JsonNode value) {
        if (value == null || !value.isString()) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        return value.asString();
    }

    /** 校验用于本人列表的日期边界顺序。 */
    private void requireDateOrder(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw AuthError.INVALID_DATE_RANGE.failure();
        }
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
