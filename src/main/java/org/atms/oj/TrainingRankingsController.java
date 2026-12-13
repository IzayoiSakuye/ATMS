package org.atms.oj;

import org.atms.auth.ApiResponse;
import org.atms.auth.AuthService.Session;
import org.atms.oj.TrainingRankingsService.Rankings;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 保留队内训练排行的现有 HTTP 入口。 */
@RestController
class TrainingRankingsController {
    private final TrainingRankingsService service;

    /** 调用队内训练排行服务。 */
    TrainingRankingsController(TrainingRankingsService service) {
        this.service = service;
    }

    /** 返回在队成员的分日训练排行。 */
    @GetMapping("/api/v1/analytics/training/rankings")
    ApiResponse<Rankings> rankings(@AuthenticationPrincipal Session actor,
            @RequestParam(name = "start_date", required = false) String start,
            @RequestParam(name = "end_date", required = false) String end,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "page_size", required = false) String pageSize) {
        return ApiResponse.success(service.rankings(actor, start, end,
                OjInput.positive(page, 1, Integer.MAX_VALUE),
                OjInput.positive(pageSize, 20, 100)));
    }
}
