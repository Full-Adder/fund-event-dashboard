package com.fund.dashboard.common.event;

public record ShareChangeEventRequest(String eventId, String eventTime, String userId, String orderId,
                                      String productCode, String direction, String shares) {
}
