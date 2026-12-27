package com.fund.dashboard.jobs;

import com.fund.dashboard.monitor.AlertMonitorService;
import com.fund.dashboard.reconcile.ReconcileService;
import com.fund.dashboard.reconcile.ReconcileService.ReconcileSummary;
import com.fund.dashboard.retention.RetentionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 运维任务调度（local / worker 角色）。多实例下允许重复执行：对账修复、清理均幂等。
 * 如需严格单活，可在此叠加 ShedLock 或 MySQL 命名锁（本版本未启用，重复执行安全）。
 */
@Component
@Profile({"local", "worker"})
public class MaintenanceScheduler {

    private static final Logger log = LoggerFactory.getLogger(MaintenanceScheduler.class);

    private final ReconcileService reconcileService;
    private final RetentionService retentionService;
    private final AlertMonitorService alertMonitorService;

    public MaintenanceScheduler(ReconcileService reconcileService, RetentionService retentionService,
                                AlertMonitorService alertMonitorService) {
        this.reconcileService = reconcileService;
        this.retentionService = retentionService;
        this.alertMonitorService = alertMonitorService;
    }

    @Scheduled(fixedDelayString = "${fund.reconcile.interval-ms:300000}",
            initialDelayString = "${fund.reconcile.initial-delay-ms:60000}")
    public void reconcile() {
        try {
            ReconcileSummary summary = reconcileService.auditAll();
            log.debug("对账完成: checkedTargets={}, diffsFixed={}", summary.checkedTargets(), summary.diffsFixed());
        } catch (Exception ex) {
            log.error("对账任务执行失败", ex);
        }
    }

    @Scheduled(fixedDelayString = "${fund.monitor.interval-ms:60000}",
            initialDelayString = "${fund.monitor.initial-delay-ms:30000}")
    public void monitor() {
        try {
            alertMonitorService.checkThresholds();
        } catch (Exception ex) {
            log.error("阈值监控任务执行失败", ex);
        }
    }

    @Scheduled(fixedDelayString = "${fund.retention.interval-ms:3600000}",
            initialDelayString = "${fund.retention.initial-delay-ms:600000}")
    public void retention() {
        try {
            retentionService.cleanupExpired();
        } catch (Exception ex) {
            log.error("事件保留清理任务执行失败", ex);
        }
    }
}
