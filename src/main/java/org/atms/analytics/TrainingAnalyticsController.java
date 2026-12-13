package org.atms.analytics;

import java.util.List;

import org.atms.analytics.TrainingAnalyticsData.Overview;
import org.atms.analytics.TrainingAnalyticsData.Trends;
import org.atms.auth.ApiResponse;
import org.atms.auth.AuthService.Session;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjError;
import org.atms.oj.OjInput;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 面向在队成员的训练只读接口。 */
@RestController
@RequestMapping("/api/v1/analytics/training")
class TrainingAnalyticsController {
    private final TrainingAnalyticsService service;

    /** 使用训练分析服务提供只读数据。 */
    TrainingAnalyticsController(TrainingAnalyticsService service) {
        this.service = service;
    }

    /** 返回所选成员的训练概览与近期比赛。 */
    @GetMapping("/users/{user_id}/overview")
    ApiResponse<Overview> overview(@AuthenticationPrincipal Session actor, @PathVariable("user_id") String userId,
            @RequestParam(name = "start_date", required = false) String start,
            @RequestParam(name = "end_date", required = false) String end) {
        return ApiResponse.success(service.overview(actor, OjInput.id(userId), start, end));
    }

    /** 返回所选成员的训练量和所选平台 Rating 趋势。 */
    @GetMapping("/trends")
    ApiResponse<Trends> trends(@AuthenticationPrincipal Session actor,
            @RequestParam(name = "start_date", required = false) String start,
            @RequestParam(name = "end_date", required = false) String end,
            @RequestParam(name = "platform", required = false) String platform,
            @RequestParam(name = "user_id", required = false) List<String> userIds) {
        return ApiResponse.success(service.trends(actor, start, end,
                platform == null ? Platform.CODEFORCES : OjInput.reportPlatform(platform),
                TrainingAnalyticsInput.members(userIds)));
    }

    /** 返回管理员选定的完整自然周训练数据。 */
    @GetMapping("/weekly-report")
    ApiResponse<TrainingWeeklyReport> weeklyReport(@AuthenticationPrincipal Session actor,
            @RequestParam(name = "week_start", required = false) String weekStart) {
        return ApiResponse.success(service.weeklyReport(actor, weekStart));
    }

    /** 沿用 OJ 平台参数原有的错误响应。 */
    @ExceptionHandler(OjError.Failure.class)
    ResponseEntity<ApiResponse<Void>> failure(OjError.Failure failure) {
        return failure.response();
    }
}
