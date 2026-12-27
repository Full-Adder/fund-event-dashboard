package com.fund.dashboard.reconcile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fund.dashboard.common.Decimals;
import com.fund.dashboard.common.TimeUtil;
import com.fund.dashboard.common.event.NavEventRequest;
import com.fund.dashboard.common.event.OrderStatusEventRequest;
import com.fund.dashboard.common.event.ShareChangeEventRequest;
import com.fund.dashboard.eventstore.entity.EventLog;
import com.fund.dashboard.eventstore.mapper.EventLogMapper;
import com.fund.dashboard.nav.NavProjectionService;
import com.fund.dashboard.nav.entity.ProductNav;
import com.fund.dashboard.nav.mapper.ProductNavMapper;
import com.fund.dashboard.orderstatus.OrderProjectionService;
import com.fund.dashboard.orderstatus.OrderStatusCalculator;
import com.fund.dashboard.orderstatus.OrderStatusCalculator.FoldResult;
import com.fund.dashboard.orderstatus.OrderStatusCalculator.StatusMove;
import com.fund.dashboard.orderstatus.entity.OrderEntity;
import com.fund.dashboard.orderstatus.mapper.OrderMapper;
import com.fund.dashboard.position.PositionProjectionService;
import com.fund.dashboard.position.ShareLedgerCalculator;
import com.fund.dashboard.position.ShareLedgerCalculator.LedgerResult;
import com.fund.dashboard.position.ShareLedgerCalculator.ShareMove;
import com.fund.dashboard.position.entity.Holding;
import com.fund.dashboard.position.mapper.HoldingMapper;
import com.fund.dashboard.reconcile.entity.ReconciliationDiff;
import com.fund.dashboard.reconcile.mapper.ReconciliationDiffMapper;
import com.fund.dashboard.statusconfig.StatusConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 对账（一期）：按事件明细重算期望值，与读模型比对；有差异则记录 reconciliation_diffs、告警并按 event_logs 重放修复。
 * 上游对账/回补数据源按需求 C-01 在 API 对齐后接入（预留扩展点）。
 */
@Service
public class ReconcileService {

    private static final Logger log = LoggerFactory.getLogger(ReconcileService.class);

    private final EventLogMapper eventLogMapper;
    private final HoldingMapper holdingMapper;
    private final OrderMapper orderMapper;
    private final ProductNavMapper productNavMapper;
    private final ReconciliationDiffMapper diffMapper;
    private final PositionProjectionService positionProjectionService;
    private final OrderProjectionService orderProjectionService;
    private final NavProjectionService navProjectionService;
    private final StatusConfigService statusConfigService;
    private final ObjectMapper objectMapper;

    public ReconcileService(EventLogMapper eventLogMapper, HoldingMapper holdingMapper, OrderMapper orderMapper,
                            ProductNavMapper productNavMapper, ReconciliationDiffMapper diffMapper,
                            PositionProjectionService positionProjectionService,
                            OrderProjectionService orderProjectionService, NavProjectionService navProjectionService,
                            StatusConfigService statusConfigService, ObjectMapper objectMapper) {
        this.eventLogMapper = eventLogMapper;
        this.holdingMapper = holdingMapper;
        this.orderMapper = orderMapper;
        this.productNavMapper = productNavMapper;
        this.diffMapper = diffMapper;
        this.positionProjectionService = positionProjectionService;
        this.orderProjectionService = orderProjectionService;
        this.navProjectionService = navProjectionService;
        this.statusConfigService = statusConfigService;
        this.objectMapper = objectMapper;
    }

    public ReconcileSummary auditAll() {
        int checked = 0;
        int diffsFixed = 0;
        for (String orderId : eventLogMapper.selectDistinctOrderIds()) {
            checked++;
            if (auditOrder(orderId)) {
                diffsFixed++;
            }
        }
        for (Map<String, Object> key : eventLogMapper.selectDistinctShareKeys()) {
            String userId = String.valueOf(key.get("userId"));
            String productCode = String.valueOf(key.get("productCode"));
            checked++;
            if (auditHolding(userId, productCode)) {
                diffsFixed++;
            }
        }
        for (String productCode : eventLogMapper.selectDistinctNavProductCodes()) {
            checked++;
            if (auditNav(productCode)) {
                diffsFixed++;
            }
        }
        if (diffsFixed > 0) {
            log.warn("ALERT 对账发现并修复 {} 个差异（共检查 {} 个对象）", diffsFixed, checked);
        }
        return new ReconcileSummary(checked, diffsFixed);
    }

    private boolean auditOrder(String orderId) {
        List<EventLog> events = eventLogMapper.selectOrderStatusEvents(orderId);
        if (events.isEmpty()) {
            return false;
        }
        List<OrderStatusEventRequest> payloads = new ArrayList<>(events.size());
        for (EventLog event : events) {
            payloads.add(readPayload(event.getPayload(), OrderStatusEventRequest.class, event.getEventId()));
        }
        String orderType = payloads.get(0).orderType();
        List<StatusMove> moves = new ArrayList<>(events.size());
        for (int i = 0; i < events.size(); i++) {
            moves.add(new StatusMove(events.get(i).getEventTime(), events.get(i).getEventId(),
                    payloads.get(i).toStatus()));
        }
        FoldResult fold = OrderStatusCalculator.fold(orderType, moves, statusConfigService.knownStatusCodes(),
                statusConfigService.transitionPairs(orderType));
        if (!fold.applied()) {
            return false;
        }
        OrderEntity current = orderMapper.selectByOrderId(orderId);
        boolean mismatch = current == null
                || !Objects.equals(current.getStatusCode(), fold.statusCode())
                || !Objects.equals(current.getStatusEffectiveAt(), fold.effectiveAt())
                || !Objects.equals(current.getIsWaiting(), fold.waiting() ? 1 : 0)
                || !Objects.equals(current.getWaitingSince(), fold.waitingSince());
        if (!mismatch) {
            return false;
        }
        String expected = "statusCode=" + fold.statusCode() + ", effectiveAt=" + fold.effectiveAt()
                + ", isWaiting=" + (fold.waiting() ? 1 : 0) + ", waitingSince=" + fold.waitingSince();
        String actual = current == null ? "MISSING"
                : "statusCode=" + current.getStatusCode() + ", effectiveAt=" + current.getStatusEffectiveAt()
                + ", isWaiting=" + current.getIsWaiting() + ", waitingSince=" + current.getWaitingSince();
        recordAndResolve("ORDER", orderId, expected, actual, "订单读模型与事件明细重算结果不一致",
                () -> orderProjectionService.rebuildOrder(orderId));
        return true;
    }

    private boolean auditHolding(String userId, String productCode) {
        List<EventLog> events = eventLogMapper.selectShareEvents(userId, productCode);
        if (events.isEmpty()) {
            return false;
        }
        List<ShareMove> moves = new ArrayList<>(events.size());
        for (EventLog event : events) {
            ShareChangeEventRequest payload = readPayload(event.getPayload(), ShareChangeEventRequest.class,
                    event.getEventId());
            moves.add(new ShareMove(event.getEventTime(), event.getEventId(), payload.direction(),
                    new BigDecimal(payload.shares())));
        }
        LedgerResult result = ShareLedgerCalculator.calculate(moves);
        Holding current = holdingMapper.selectOne(userId, productCode);
        boolean mismatch;
        if (current == null) {
            mismatch = result.shares().signum() != 0 || result.pendingSellCount() > 0;
        } else {
            mismatch = current.getShares().compareTo(result.shares()) != 0
                    || !Objects.equals(current.getPendingSellCount(), result.pendingSellCount())
                    || !Objects.equals(current.getOldestPendingAt(), result.oldestPendingAt());
        }
        if (!mismatch) {
            return false;
        }
        String expected = "shares=" + result.shares().toPlainString() + ", pendingSellCount=" + result.pendingSellCount()
                + ", oldestPendingAt=" + result.oldestPendingAt();
        String actual = current == null ? "MISSING"
                : "shares=" + current.getShares().toPlainString() + ", pendingSellCount="
                + current.getPendingSellCount() + ", oldestPendingAt=" + current.getOldestPendingAt();
        recordAndResolve("HOLDING", userId + "|" + productCode, expected, actual,
                "持仓读模型与事件明细重算结果不一致",
                () -> positionProjectionService.rebuildShare(userId, productCode));
        return true;
    }

    private boolean auditNav(String productCode) {
        EventLog latest = eventLogMapper.selectLatestNavEvent(productCode);
        if (latest == null) {
            return false;
        }
        NavEventRequest payload = readPayload(latest.getPayload(), NavEventRequest.class, latest.getEventId());
        BigDecimal expectedNav = Decimals.parsePositive(payload.nav(), "nav", 4);
        LocalDateTime expectedNavTime = latest.getEventTime();
        String expectedEventId = latest.getEventId();
        ProductNav current = productNavMapper.selectByProductCode(productCode);
        boolean mismatch = current == null
                || current.getNav().compareTo(expectedNav) != 0
                || !Objects.equals(current.getNavTime(), expectedNavTime)
                || !Objects.equals(current.getLatestEventId(), expectedEventId);
        if (!mismatch) {
            return false;
        }
        String expected = "nav=" + expectedNav.toPlainString() + ", navTime=" + expectedNavTime
                + ", latestEventId=" + expectedEventId;
        String actual = current == null ? "MISSING"
                : "nav=" + current.getNav().setScale(4, RoundingMode.UNNECESSARY).toPlainString() + ", navTime="
                + current.getNavTime() + ", latestEventId=" + current.getLatestEventId();
        recordAndResolve("NAV", productCode, expected, actual, "最新净值读模型与事件明细不一致",
                () -> navProjectionService.rebuildNav(productCode));
        return true;
    }

    private void recordAndResolve(String diffType, String targetKey, String expectedValue, String actualValue,
                                  String detail, Runnable fixAction) {
        ReconciliationDiff diff = new ReconciliationDiff();
        diff.setDiffType(diffType);
        diff.setTargetKey(targetKey);
        diff.setExpectedValue(expectedValue);
        diff.setActualValue(actualValue);
        diff.setDetail(detail);
        diff.setIsResolved(0);
        diffMapper.insert(diff);
        log.warn("ALERT 对账差异: type={}, targetKey={}, expected=[{}], actual=[{}]", diffType, targetKey, expectedValue,
                actualValue);
        fixAction.run();
        diffMapper.markResolved(diff.getId(), TimeUtil.now());
    }

    private <T> T readPayload(String payload, Class<T> type, String eventId) {
        try {
            return objectMapper.readValue(payload, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("对账解析事件报文失败: " + eventId, ex);
        }
    }

    public record ReconcileSummary(int checkedTargets, int diffsFixed) {
    }
}
