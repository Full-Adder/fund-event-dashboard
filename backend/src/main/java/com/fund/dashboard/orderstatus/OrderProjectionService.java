package com.fund.dashboard.orderstatus;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fund.dashboard.common.Decimals;
import com.fund.dashboard.common.TimeUtil;
import com.fund.dashboard.common.event.OrderStatusEventRequest;
import com.fund.dashboard.dashboard.mapper.UserDashboardMapper;
import com.fund.dashboard.eventstore.entity.EventLog;
import com.fund.dashboard.eventstore.mapper.EventLogMapper;
import com.fund.dashboard.orderstatus.OrderStatusCalculator.FoldResult;
import com.fund.dashboard.orderstatus.OrderStatusCalculator.StatusMove;
import com.fund.dashboard.orderstatus.mapper.OrderMapper;
import com.fund.dashboard.statusconfig.StatusConfigService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class OrderProjectionService {

    private final EventLogMapper eventLogMapper;
    private final OrderMapper orderMapper;
    private final UserDashboardMapper userDashboardMapper;
    private final StatusConfigService statusConfigService;
    private final ObjectMapper objectMapper;

    public OrderProjectionService(EventLogMapper eventLogMapper, OrderMapper orderMapper,
                                  UserDashboardMapper userDashboardMapper, StatusConfigService statusConfigService,
                                  ObjectMapper objectMapper) {
        this.eventLogMapper = eventLogMapper;
        this.orderMapper = orderMapper;
        this.userDashboardMapper = userDashboardMapper;
        this.statusConfigService = statusConfigService;
        this.objectMapper = objectMapper;
    }

    /**
     * 按订单从事件明细全量重放订单状态，覆盖订单读模型。
     * 首条事件即无法解释且尚无任何生效状态时不创建订单行；已有生效状态时保持最近生效状态并标记 is_waiting。
     */
    @Transactional
    public OrderProjection rebuildOrder(String orderId) {
        List<EventLog> events = eventLogMapper.selectOrderStatusEvents(orderId);
        if (events.isEmpty()) {
            return null;
        }
        List<OrderStatusEventRequest> payloads = new ArrayList<>(events.size());
        for (EventLog event : events) {
            payloads.add(readPayload(event));
        }
        OrderStatusEventRequest meta = payloads.get(0);
        List<StatusMove> moves = new ArrayList<>(events.size());
        for (int i = 0; i < events.size(); i++) {
            moves.add(new StatusMove(events.get(i).getEventTime(), events.get(i).getEventId(),
                    payloads.get(i).toStatus()));
        }
        FoldResult fold = OrderStatusCalculator.fold(meta.orderType(), moves,
                statusConfigService.knownStatusCodes(), statusConfigService.transitionPairs(meta.orderType()));
        if (!fold.applied()) {
            return new OrderProjection(orderId, meta.userId(), false, null, fold.waiting());
        }
        BigDecimal orderAmount = Decimals.parsePositive(meta.orderAmount(), "orderAmount", 2);
        orderMapper.upsert(orderId, meta.userId(), meta.orderType(), meta.productCode(), orderAmount,
                fold.statusCode(), fold.effectiveAt(), fold.waiting() ? 1 : 0, fold.waitingSince());
        userDashboardMapper.upsertDataUpdatedAt(meta.userId(), TimeUtil.now());
        return new OrderProjection(orderId, meta.userId(), true, fold.statusCode(), fold.waiting());
    }

    private OrderStatusEventRequest readPayload(EventLog event) {
        try {
            return objectMapper.readValue(event.getPayload(), OrderStatusEventRequest.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("状态事件报文解析失败: " + event.getEventId(), ex);
        }
    }

    public record OrderProjection(String orderId, String userId, boolean applied, String statusCode, boolean waiting) {
    }
}
