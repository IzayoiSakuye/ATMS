package org.atms.oj;

import static org.atms.oj.OjInput.id;
import static org.atms.oj.OjInput.platform;

import java.util.List;

import org.atms.auth.ApiResponse;
import org.atms.auth.AuthService.Session;
import org.atms.oj.OjData.AccountView;
import org.atms.oj.OjData.BatchQueued;
import org.atms.oj.OjData.BindResult;
import org.atms.oj.OjData.Latest;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjData.PlatformView;
import org.atms.oj.OjData.Queued;
import org.atms.oj.OjData.SyncView;
import org.atms.oj.OjReportData.Contest;
import org.atms.oj.OjReportData.Daily;
import org.atms.oj.OjReportData.DailyInput;
import org.atms.oj.OjReportData.RefreshInput;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ObjectNode;

/** 提供首版 OJ 绑定、同步和个人主页日终统计接口。 */
@RestController
@RequestMapping("/api/v1")
class OjController {
    private static final String USER_ACCOUNTS = "/users/{user_id}/oj-accounts";
    private static final String ACCOUNTS = "/oj-accounts";
    private static final String ACCOUNT = ACCOUNTS + "/{account_id}";
    private static final PlatformView CODEFORCES = new PlatformView(Platform.CODEFORCES, "Codeforces", "HANDLE",
            "Handle", true, List.of("PROFILE", "STATISTIC", "SUBMISSION", "CONTEST", "RATING"));

    private final OjService service;
    private final OjReportService reports;

    /** 将 HTTP 请求交给 OJ 应用服务。 */
    OjController(OjService service, OjReportService reports) {
        this.service = service;
        this.reports = reports;
    }

    /** 向已认证用户公布当前平台及可同步的数据。 */
    @GetMapping("/oj-platforms")
    ApiResponse<List<PlatformView>> platforms() {
        return ApiResponse.success(List.of(CODEFORCES));
    }

    /** 核验账号并创建绑定，同一账号重复绑定返回原记录与 HTTP 200。 */
    @PostMapping(path = USER_ACCOUNTS, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ApiResponse<AccountView>> bind(@AuthenticationPrincipal Session actor,
            @PathVariable("user_id") String userId, @RequestBody Binding request) {
        BindResult result = service.bind(actor, id(userId), platform(request.platform(), false), request.identifier());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.success(result.account()));
    }

    /** 查询本地绑定，可显式包含解绑历史。 */
    @GetMapping(USER_ACCOUNTS)
    ApiResponse<List<AccountView>> accounts(@AuthenticationPrincipal Session actor,
            @PathVariable("user_id") String userId,
            @RequestParam(name = "include_unbound", required = false) String includeUnbound) {
        return ApiResponse.success(service.list(actor, id(userId), OjInput.includeUnbound(includeUnbound)));
    }

    /** 在同一外部账号得到确认时修正标识。 */
    @PatchMapping(path = ACCOUNT, consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<AccountView> patch(@AuthenticationPrincipal Session actor,
            @PathVariable("account_id") String accountId, @RequestBody Identifier request) {
        return ApiResponse.success(service.patch(actor, id(accountId), request.identifier()));
    }

    /** 解绑原账号并返回空响应。 */
    @DeleteMapping(ACCOUNT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unbind(@AuthenticationPrincipal Session actor, @PathVariable("account_id") String accountId) {
        service.unbind(actor, id(accountId));
    }

    /** 提交单账号后台同步任务。 */
    @PostMapping(ACCOUNT + "/sync")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApiResponse<Queued> queue(@AuthenticationPrincipal Session actor, @PathVariable("account_id") String accountId) {
        return ApiResponse.success(service.queue(actor, id(accountId)));
    }

    /** 查询异步同步任务及最近已发布的数据覆盖区间。 */
    @GetMapping(ACCOUNT + "/sync-status")
    ApiResponse<SyncView> syncStatus(@AuthenticationPrincipal Session actor,
            @PathVariable("account_id") String accountId) {
        return ApiResponse.success(service.syncStatus(actor, id(accountId)));
    }

    /** 管理员按平台触发全队后台同步。 */
    @PostMapping(ACCOUNTS + "/sync")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApiResponse<BatchQueued> queueTeam(@AuthenticationPrincipal Session actor, @RequestBody(required = false) Batch request) {
        return ApiResponse.success(service.queueTeam(actor, platform(request == null ? null : request.platform(), true)));
    }

    /** 读取本人或管理员可见的最新日终累计快照。 */
    @GetMapping("/statistics/{user_id}/latest")
    ApiResponse<Latest> latest(@AuthenticationPrincipal Session actor, @PathVariable("user_id") String userId,
            @RequestParam(name = "platform", required = false) String platform) {
        return ApiResponse.success(service.latest(actor, id(userId), platform(platform, true)));
    }

    /** 查询本人的日练填报与已覆盖的自动日报。 */
    @GetMapping("/oj-reports/daily")
    ApiResponse<List<Daily>> daily(@AuthenticationPrincipal Session actor,
            @RequestParam(name = "platform", required = false) String platform,
            @RequestParam(name = "account_id", required = false) String accountId,
            @RequestParam(name = "date_from", required = false) String dateFrom,
            @RequestParam(name = "date_to", required = false) String dateTo) {
        return ApiResponse.success(reports.daily(actor, platform == null ? null : OjInput.reportPlatform(platform),
                accountId == null ? null : id(accountId), OjInput.reportDate(dateFrom), OjInput.reportDate(dateTo)));
    }

    /** 保存或更正本人的日练日报。 */
    @PutMapping(path = "/oj-reports/daily", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Daily> saveDaily(@AuthenticationPrincipal Session actor, @RequestBody DailyInput input) {
        return ApiResponse.success(reports.saveDaily(actor, input));
    }

    /** 只为本人的有效 CF 绑定入队指定日刷新。 */
    @PostMapping(path = "/oj-reports/daily/refresh", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApiResponse<Queued> refresh(@AuthenticationPrincipal Session actor, @RequestBody RefreshInput input) {
        return ApiResponse.success(reports.refresh(actor, input));
    }

    /** 查询本人的比赛补录。 */
    @GetMapping("/oj-reports/contests")
    ApiResponse<List<Contest>> contests(@AuthenticationPrincipal Session actor,
            @RequestParam(name = "platform", required = false) String platform,
            @RequestParam(name = "account_id", required = false) String accountId,
            @RequestParam(name = "date_from", required = false) String dateFrom,
            @RequestParam(name = "date_to", required = false) String dateTo) {
        return ApiResponse.success(reports.contests(actor, platform == null ? null : OjInput.reportPlatform(platform),
                accountId == null ? null : id(accountId), OjInput.reportDate(dateFrom), OjInput.reportDate(dateTo)));
    }

    /** 创建本人比赛补录。 */
    @PostMapping(path = "/oj-reports/contests", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Contest> createContest(@AuthenticationPrincipal Session actor, @RequestBody ObjectNode input) {
        return ApiResponse.success(reports.createContest(actor, input));
    }

    /** 按内部记录 ID 更正本人的比赛补录。 */
    @PatchMapping(path = "/oj-reports/contests/{report_id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Contest> patchContest(@AuthenticationPrincipal Session actor, @PathVariable("report_id") String reportId,
            @RequestBody ObjectNode patch) {
        return ApiResponse.success(reports.patchContest(actor, id(reportId), patch));
    }

    /** 映射 OJ 业务异常，沿用 API 公共信封。 */
    @ExceptionHandler(OjError.Failure.class)
    ResponseEntity<ApiResponse<Void>> failure(OjError.Failure failure) {
        var response = ResponseEntity.status(failure.error.status);
        if (failure.retryAfter != null) {
            response.header(HttpHeaders.RETRY_AFTER, failure.retryAfter.toString());
        }
        return response.body(new ApiResponse<>(failure.error.name(), failure.error.message, null));
    }

    /** 新绑定所需的平台和 Handle。 */
    record Binding(String platform, String identifier) {}

    /** 只允许修正同一外部账号的 Handle。 */
    record Identifier(String identifier) {}

    /** 可指定需要批量同步的平台。 */
    record Batch(String platform) {}
}
