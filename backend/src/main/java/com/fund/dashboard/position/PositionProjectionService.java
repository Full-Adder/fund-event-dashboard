package com.fund.dashboard.position;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fund.dashboard.common.TimeUtil;
import com.fund.dashboard.common.event.ShareChangeEventRequest;
import com.fund.dashboard.dashboard.mapper.UserDashboardMapper;
import com.fund.dashboard.eventstore.entity.EventLog;
import com.fund.dashboard.eventstore.mapper.EventLogMapper;
import com.fund.dashboard.position.ShareLedgerCalculator.LedgerResult;
import com.fund.dashboard.position.ShareLedgerCalculator.ShareMove;
import com.fund.dashboard.position.mapper.HoldingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class PositionProjectionService {

    private final EventLogMapper eventLogMapper;
    private final HoldingMapper holdingMapper;
    private final UserDashboardMapper userDashboardMapper;
    private final ObjectMapper objectMapper;

    public PositionProjectionService(EventLogMapper eventLogMapper, HoldingMapper holdingMapper,
                                     UserDashboardMapper userDashboardMapper, ObjectMapper objectMapper) {
        this.eventLogMapper = eventLogMapper;
        this.holdingMapper = holdingMapper;
        this.userDashboardMapper = userDashboardMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 按用户 + 产品从事件明细全量重放份额，覆盖持仓读模型并更新用户数据更新时间。
     * 没有事件时返回 null（不创建零份额占位行）。
     */
    @Transactional
    public PositionProjection rebuildShare(String userId, String productCode) {
        List<EventLog> events = eventLogMapper.selectShareEvents(userId, productCode);
        if (events.isEmpty()) {
            return null;
        }
        List<ShareMove> moves = new ArrayList<>(events.size());
        for (EventLog event : events) {
            ShareChangeEventRequest payload = readPayload(event);
            moves.add(new ShareMove(event.getEventTime(), event.getEventId(), payload.direction(),
                    new BigDecimal(payload.shares())));
        }
        LedgerResult result = ShareLedgerCalculator.calculate(moves);
        holdingMapper.upsert(userId, productCode, result.shares(), result.pendingSellCount(), result.oldestPendingAt());
        userDashboardMapper.upsertDataUpdatedAt(userId, TimeUtil.now());
        return new PositionProjection(userId, productCode, result.shares(), result.pendingSellCount(),
                result.oldestPendingAt());
    }

    private ShareChangeEventRequest readPayload(EventLog event) {
        try {
            return objectMapper.readValue(event.getPayload(), ShareChangeEventRequest.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("份额事件报文解析失败: " + event.getEventId(), ex);
        }
    }

    public record PositionProjection(String userId, String productCode, BigDecimal shares, int pendingSellCount,
                                     LocalDateTime oldestPendingAt) {
    }
}
