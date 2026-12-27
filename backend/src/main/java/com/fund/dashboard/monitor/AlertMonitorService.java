package com.fund.dashboard.monitor;

import com.fund.dashboard.common.TimeUtil;
import com.fund.dashboard.orderstatus.entity.OrderEntity;
import com.fund.dashboard.orderstatus.mapper.OrderMapper;
import com.fund.dashboard.position.entity.Holding;
import com.fund.dashboard.position.mapper.HoldingMapper;
import com.fund.dashboard.statusconfig.ConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/** 阈值监控：份额挂起 / 订单状态等待超过配置阈值时输出告警日志（可接入 Prometheus/Alertmanager）。 */
@Service
public class AlertMonitorService {

    private static final Logger log = LoggerFactory.getLogger(AlertMonitorService.class);

    private final HoldingMapper holdingMapper;
    private final OrderMapper orderMapper;
    private final ConfigService configService;

    public AlertMonitorService(HoldingMapper holdingMapper, OrderMapper orderMapper, ConfigService configService) {
        this.holdingMapper = holdingMapper;
        this.orderMapper = orderMapper;
        this.configService = configService;
    }

    public void checkThresholds() {
        LocalDateTime now = TimeUtil.now();
        long pendingThresholdSeconds = configService.getLong("pending_threshold_seconds", 300);
        long waitingThresholdSeconds = configService.getLong("status_wait_threshold_seconds", 300);
        List<Holding> stalePending = holdingMapper.selectStalePending(now.minusSeconds(pendingThresholdSeconds));
        if (!stalePending.isEmpty()) {
            log.warn("ALERT 份额卖出挂起超过 {} 秒: count={}, oldestPendingAt={}", pendingThresholdSeconds,
                    stalePending.size(), stalePending.get(0).getOldestPendingAt());
        }
        List<OrderEntity> staleWaiting = orderMapper.selectStaleWaiting(now.minusSeconds(waitingThresholdSeconds));
        if (!staleWaiting.isEmpty()) {
            log.warn("ALERT 订单状态等待缺失事件超过 {} 秒: count={}, oldestWaitingSince={}", waitingThresholdSeconds,
                    staleWaiting.size(), staleWaiting.get(0).getWaitingSince());
        }
    }
}
