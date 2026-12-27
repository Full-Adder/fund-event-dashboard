package com.fund.dashboard.dashboard.dto;

import java.util.List;

public record UserSnapshot(String userId, List<OrderView> recentOrders, List<HoldingSnapshot> holdings,
                           String dataUpdatedAt) {
}
