package com.fund.dashboard.dashboard.dto;

import java.util.List;

public record DashboardData(String userId, List<OrderView> recentOrders, List<HoldingView> holdings,
                            String totalHoldingAmount, String dataUpdatedAt) {
}
