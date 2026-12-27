package com.fund.dashboard.dashboard.dto;

public record OrderView(String orderId, String orderType, String productCode, String orderAmount, String statusCode,
                        String statusName, String updatedAt) {
}
