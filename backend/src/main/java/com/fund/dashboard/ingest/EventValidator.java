package com.fund.dashboard.ingest;

import com.fund.dashboard.common.BusinessException;
import com.fund.dashboard.common.Decimals;
import com.fund.dashboard.common.Validators;
import com.fund.dashboard.common.event.NavEventRequest;
import com.fund.dashboard.common.event.OrderStatusEventRequest;
import com.fund.dashboard.common.event.ShareChangeEventRequest;

public final class EventValidator {

    private EventValidator() {
    }

    public static void validateOrderStatus(OrderStatusEventRequest request) {
        if (request == null) {
            throw BusinessException.invalidParam("请求体不能为空");
        }
        Validators.requireId(request.eventId(), "eventId");
        Validators.requireEventTime(request.eventTime());
        Validators.requireId(request.userId(), "userId");
        Validators.requireId(request.orderId(), "orderId");
        Validators.requireOrderType(request.orderType());
        Validators.requireId(request.productCode(), "productCode");
        Decimals.parsePositive(request.orderAmount(), "orderAmount", 2);
        Validators.requireStatus(request.toStatus(), "toStatus");
    }

    public static void validateShareChange(ShareChangeEventRequest request) {
        if (request == null) {
            throw BusinessException.invalidParam("请求体不能为空");
        }
        Validators.requireId(request.eventId(), "eventId");
        Validators.requireEventTime(request.eventTime());
        Validators.requireId(request.userId(), "userId");
        Validators.requireId(request.orderId(), "orderId");
        Validators.requireId(request.productCode(), "productCode");
        Validators.requireDirection(request.direction());
        Decimals.parsePositive(request.shares(), "shares", 2);
    }

    public static void validateNav(NavEventRequest request) {
        if (request == null) {
            throw BusinessException.invalidParam("请求体不能为空");
        }
        Validators.requireId(request.eventId(), "eventId");
        Validators.requireEventTime(request.eventTime());
        Validators.requireId(request.productCode(), "productCode");
        Decimals.parsePositive(request.nav(), "nav", 4);
    }
}
