package com.fund.dashboard.common.event;

public record OrderStatusEventRequest(String eventId, String eventTime, String userId, String orderId,
                                      String orderType, String productCode, String orderAmount, String toStatus) {
}
