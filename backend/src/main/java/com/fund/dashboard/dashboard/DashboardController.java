package com.fund.dashboard.dashboard;

import com.fund.dashboard.common.ApiResponse;
import com.fund.dashboard.dashboard.dto.DashboardData;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
@Profile({"local", "query"})
public class DashboardController {

    private final DashboardQueryService dashboardQueryService;

    public DashboardController(DashboardQueryService dashboardQueryService) {
        this.dashboardQueryService = dashboardQueryService;
    }

    @GetMapping("/{userId}/getKanBan")
    public ApiResponse<DashboardData> getKanBan(@PathVariable("userId") String userId) {
        return ApiResponse.ok("success", dashboardQueryService.getDashboard(userId));
    }
}
