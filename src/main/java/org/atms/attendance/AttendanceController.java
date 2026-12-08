package org.atms.attendance;

import static org.atms.attendance.AttendanceInput.id;
import static org.atms.attendance.AttendanceInput.pagination;

import org.atms.attendance.AttendanceData.CreatedSession;
import org.atms.attendance.AttendanceData.HistoryItem;
import org.atms.attendance.AttendanceData.LeaveResult;
import org.atms.attendance.AttendanceData.LeaveView;
import org.atms.attendance.AttendanceData.ListedSession;
import org.atms.attendance.AttendanceData.Page;
import org.atms.attendance.AttendanceData.RecordView;
import org.atms.attendance.AttendanceData.SessionDetails;
import org.atms.attendance.AttendanceData.SessionView;
import org.atms.attendance.AttendanceInput.Correction;
import org.atms.attendance.AttendanceInput.Creation;
import org.atms.attendance.AttendanceInput.LeaveRequest;
import org.atms.auth.ApiResponse;
import org.atms.auth.AuthService.Session;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 提供考勤场次、本人签到、按日请假和管理员操作的第 7 节路由。 */
@RestController
@RequestMapping("/api/v1")
class AttendanceController {
    private static final String SESSIONS = "/attendance-sessions";
    private static final String SESSION = SESSIONS + "/{session_id}";
    private static final String USER = "/users/{user_id}";
    private static final String LEAVES = "/attendance-leaves";
    private static final String RECORDS = "/attendance-records";

    private final AttendanceService attendance;

    /**
     * @param attendance 负责鉴定访问权限及执行考勤业务的服务
     */
    AttendanceController(AttendanceService attendance) {
        this.attendance = attendance;
    }

    /**
     * 由管理员创建场次。
     *
     * @param actor JWT 当前身份
     * @param request 场次资料和可选参与者名单
     * @return HTTP 201，包含新场次和应参加人数
     */
    @PostMapping(path = SESSIONS, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<CreatedSession> create(@AuthenticationPrincipal Session actor, @RequestBody Creation request) {
        return ApiResponse.success(attendance.create(actor, request));
    }

    /**
     * 分页读取可见场次。
     *
     * @param actor JWT 当前身份
     * @param start 上海区间起始日
     * @param end 上海区间排他终止日
     * @param status 可选场次状态
     * @param page 可选页码
     * @param pageSize 可选页大小
     * @return 带本人记录的场次列表
     */
    @GetMapping(SESSIONS)
    ApiResponse<Page<ListedSession>> sessions(@AuthenticationPrincipal Session actor,
            @RequestParam(name = "start_date", required = false) String start,
            @RequestParam(name = "end_date", required = false) String end,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "page_size", required = false) String pageSize) {
        return ApiResponse.success(attendance.sessions(actor, start, end, status, pagination(page, pageSize)));
    }

    /**
     * 返回场次详情。
     *
     * @param actor JWT 当前身份
     * @param sessionId 场次字符串主键
     * @return 场次信息、汇总及本人记录
     */
    @GetMapping(SESSION)
    ApiResponse<SessionDetails> details(@AuthenticationPrincipal Session actor,
                                       @PathVariable("session_id") String sessionId) {
        return ApiResponse.success(attendance.details(actor, id(sessionId)));
    }

    /**
     * 对当前用户执行服务端签到。
     *
     * @param actor JWT 当前身份
     * @param sessionId 场次字符串主键
     * @return 本人的考勤结果
     */
    @PostMapping(SESSION + "/check-in")
    ApiResponse<RecordView> checkIn(@AuthenticationPrincipal Session actor,
                                    @PathVariable("session_id") String sessionId) {
        return ApiResponse.success(attendance.checkIn(actor, id(sessionId)));
    }

    /**
     * 为当前用户登记按日请假。
     *
     * @param actor JWT 当前身份
     * @param request 请假日期和理由
     * @return 首次登记返回 HTTP 201，相同登记重试返回 HTTP 200
     */
    @PostMapping(path = LEAVES, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ApiResponse<LeaveView>> requestLeave(@AuthenticationPrincipal Session actor,
                                                        @RequestBody LeaveRequest request) {
        LeaveResult result = attendance.requestLeave(actor, request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.success(result.leave()));
    }

    /**
     * 查询授权用户的请假登记。
     *
     * @param actor JWT 当前身份
     * @param userId 请假所属的字符串用户主键
     * @param start 上海区间起始日
     * @param end 上海区间排他终止日
     * @param page 可选页码
     * @param pageSize 可选页大小
     * @return 包含理由的请假分页
     */
    @GetMapping(USER + LEAVES)
    ApiResponse<Page<LeaveView>> leaves(@AuthenticationPrincipal Session actor, @PathVariable("user_id") String userId,
            @RequestParam(name = "start_date", required = false) String start,
            @RequestParam(name = "end_date", required = false) String end,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "page_size", required = false) String pageSize) {
        return ApiResponse.success(attendance.leaves(actor, id(userId), start, end, pagination(page, pageSize)));
    }

    /**
     * 由管理员分页查询场次明细。
     *
     * @param actor JWT 当前身份
     * @param sessionId 场次字符串主键
     * @param status 可选考勤状态
     * @param page 可选页码
     * @param pageSize 可选页大小
     * @return 该场次的参与记录分页
     */
    @GetMapping(SESSION + "/records")
    ApiResponse<Page<RecordView>> records(@AuthenticationPrincipal Session actor,
            @PathVariable("session_id") String sessionId,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "page_size", required = false) String pageSize) {
        return ApiResponse.success(attendance.records(actor, id(sessionId), status, pagination(page, pageSize)));
    }

    /**
     * 由管理员结束已开始的场次。
     *
     * @param actor JWT 当前身份
     * @param sessionId 场次字符串主键
     * @return 已结束的场次
     */
    @PostMapping(SESSION + "/close")
    ApiResponse<SessionView> close(@AuthenticationPrincipal Session actor,
                                   @PathVariable("session_id") String sessionId) {
        return ApiResponse.success(attendance.close(actor, id(sessionId)));
    }

    /**
     * 由管理员取消未截止场次。
     *
     * @param actor JWT 当前身份
     * @param sessionId 场次字符串主键
     * @return 已取消的场次
     */
    @PostMapping(SESSION + "/cancel")
    ApiResponse<SessionView> cancel(@AuthenticationPrincipal Session actor,
                                    @PathVariable("session_id") String sessionId) {
        return ApiResponse.success(attendance.cancel(actor, id(sessionId)));
    }

    /**
     * 由管理员修正考勤结果。
     *
     * @param actor JWT 当前身份
     * @param recordId 记录字符串主键
     * @param request 修正后的结果和审计原因
     * @return 更新后的考勤记录
     */
    @PatchMapping(path = RECORDS + "/{record_id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<RecordView> correct(@AuthenticationPrincipal Session actor, @PathVariable("record_id") String recordId,
                                    @RequestBody Correction request) {
        return ApiResponse.success(attendance.correct(actor, id(recordId), request));
    }

    /**
     * 查询授权用户的个人历史。
     *
     * @param actor JWT 当前身份
     * @param userId 记录所属的字符串用户主键
     * @param start 上海区间起始日
     * @param end 上海区间排他终止日
     * @param status 可选考勤状态
     * @param page 可选页码
     * @param pageSize 可选页大小
     * @return 带场次信息的考勤历史分页
     */
    @GetMapping(USER + RECORDS)
    ApiResponse<Page<HistoryItem>> history(@AuthenticationPrincipal Session actor,
            @PathVariable("user_id") String userId,
            @RequestParam(name = "start_date", required = false) String start,
            @RequestParam(name = "end_date", required = false) String end,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "page_size", required = false) String pageSize) {
        return ApiResponse.success(attendance.history(actor, id(userId), start, end, status, pagination(page, pageSize)));
    }
}
