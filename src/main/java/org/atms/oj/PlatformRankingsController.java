package org.atms.oj;

import org.atms.auth.ApiResponse;
import org.atms.auth.AuthService.Session;
import org.atms.oj.PlatformRankingsService.Rankings;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 面向管理员的同平台成员对比接口。 */
@RestController
class PlatformRankingsController {
    private final PlatformRankingsService service;

    PlatformRankingsController(PlatformRankingsService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/analytics/rankings")
    ApiResponse<Rankings> rankings(@AuthenticationPrincipal Session actor,
            @RequestParam(name = "platform", required = false) String platform,
            @RequestParam(name = "start_date", required = false) String start,
            @RequestParam(name = "end_date", required = false) String end,
            @RequestParam(name = "metric", required = false) String metric,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "page_size", required = false) String pageSize) {
        return ApiResponse.success(service.rankings(actor, platform, start, end, metric, page, pageSize));
    }

    @ExceptionHandler(OjError.Failure.class)
    ResponseEntity<ApiResponse<Void>> failure(OjError.Failure failure) {
        return ResponseEntity.status(failure.error.status)
                .body(new ApiResponse<>(failure.error.name(), failure.error.message, null));
    }
}
