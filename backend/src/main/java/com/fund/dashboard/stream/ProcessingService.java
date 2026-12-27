package com.fund.dashboard.stream;

import com.fund.dashboard.common.TimeUtil;
import com.fund.dashboard.common.event.EventType;
import com.fund.dashboard.config.CacheProperties;
import com.fund.dashboard.config.ProcessingProperties;
import com.fund.dashboard.dashboard.DashboardCacheService;
import com.fund.dashboard.dashboard.DashboardCacheService.NavCacheEntry;
import com.fund.dashboard.nav.NavProjectionService;
import com.fund.dashboard.nav.entity.ProductNav;
import com.fund.dashboard.orderstatus.OrderProjectionService;
import com.fund.dashboard.position.PositionProjectionService;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.RoundingMode;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 事件处理调度：事件进入短等待窗口后，按 key 在固定条带（单线程）内确定性重放读模型。
 * 同一 key 串行；不同 key 可并行。读模型事务提交后再失效缓存（并做延迟二次删除）。
 */
@Service
@Profile({"local", "worker"})
public class ProcessingService {

    private static final Logger log = LoggerFactory.getLogger(ProcessingService.class);

    private final PositionProjectionService positionProjectionService;
    private final OrderProjectionService orderProjectionService;
    private final NavProjectionService navProjectionService;
    private final DashboardCacheService cacheService;
    private final CacheProperties cacheProperties;
    private final ProcessingProperties processingProperties;
    private final MeterRegistry meterRegistry;
    private final ScheduledExecutorService timer;
    private final ExecutorService[] stripes;

    public ProcessingService(PositionProjectionService positionProjectionService,
                             OrderProjectionService orderProjectionService, NavProjectionService navProjectionService,
                             DashboardCacheService cacheService, CacheProperties cacheProperties,
                             ProcessingProperties processingProperties, MeterRegistry meterRegistry) {
        this.positionProjectionService = positionProjectionService;
        this.orderProjectionService = orderProjectionService;
        this.navProjectionService = navProjectionService;
        this.cacheService = cacheService;
        this.cacheProperties = cacheProperties;
        this.processingProperties = processingProperties;
        this.meterRegistry = meterRegistry;
        this.timer = Executors.newSingleThreadScheduledExecutor(daemonFactory("fund-event-timer"));
        int stripeCount = Math.max(1, processingProperties.getStripes());
        this.stripes = new ExecutorService[stripeCount];
        for (int i = 0; i < stripeCount; i++) {
            this.stripes[i] = Executors.newSingleThreadExecutor(daemonFactory("fund-event-stripe-" + i));
        }
    }

    public void scheduleRefresh(EventType type, String key) {
        try {
            timer.schedule(() -> dispatch(type, key, 0), processingProperties.getWaitWindowMs(), TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ex) {
            log.debug("调度器已关闭，忽略刷新调度: type={}, key={}", type, key);
        }
    }

    private void dispatch(EventType type, String key, int attempt) {
        int index = Math.floorMod((type.name() + "|" + key).hashCode(), stripes.length);
        try {
            stripes[index].execute(() -> refreshWithRetry(type, key, attempt));
        } catch (RejectedExecutionException ex) {
            log.debug("处理线程池已关闭，忽略刷新任务: type={}, key={}", type, key);
        }
    }

    private void refreshWithRetry(EventType type, String key, int attempt) {
        try {
            refresh(type, key);
            meterRegistry.counter("fund.processing.refresh", "type", type.name(), "result", "ok").increment();
        } catch (Exception ex) {
            meterRegistry.counter("fund.processing.refresh", "type", type.name(), "result", "error").increment();
            log.warn("刷新读模型失败: type={}, key={}, attempt={}, reason={}", type, key, attempt, ex.getMessage());
            if (attempt < processingProperties.getRefreshRetryTimes()) {
                try {
                    timer.schedule(() -> dispatch(type, key, attempt + 1), processingProperties.getRefreshRetryDelayMs(),
                            TimeUnit.MILLISECONDS);
                } catch (RejectedExecutionException ignored) {
                    // 应用关闭中
                }
            } else {
                log.error("刷新读模型最终失败，等待对账修复: type={}, key={}", type, key, ex);
            }
        }
    }

    private void refresh(EventType type, String key) {
        switch (type) {
            case SHARE_CHANGE -> {
                int separator = key == null ? -1 : key.indexOf('|');
                if (separator <= 0 || separator == key.length() - 1) {
                    log.warn("非法份额分区键: {}", key);
                    return;
                }
                String userId = key.substring(0, separator);
                String productCode = key.substring(separator + 1);
                PositionProjectionService.PositionProjection projection =
                        positionProjectionService.rebuildShare(userId, productCode);
                if (projection != null) {
                    evictUser(userId);
                }
            }
            case ORDER_STATUS -> {
                OrderProjectionService.OrderProjection projection = orderProjectionService.rebuildOrder(key);
                if (projection != null && projection.applied()) {
                    evictUser(projection.userId());
                }
            }
            case NAV -> {
                ProductNav nav = navProjectionService.rebuildNav(key);
                if (nav != null) {
                    cacheService.putLatestNav(new NavCacheEntry(key,
                            nav.getNav().setScale(4, RoundingMode.UNNECESSARY).toPlainString(),
                            TimeUtil.format(nav.getNavTime()), nav.getLatestEventId()));
                }
            }
        }
    }

    private void evictUser(String userId) {
        cacheService.evictUser(userId);
        try {
            timer.schedule(() -> cacheService.evictUser(userId), cacheProperties.getDelayedDoubleDeleteMs(),
                    TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // 应用关闭中
        }
    }

    @PreDestroy
    public void shutdown() {
        timer.shutdownNow();
        for (ExecutorService stripe : stripes) {
            stripe.shutdownNow();
        }
    }

    private static ThreadFactory daemonFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
