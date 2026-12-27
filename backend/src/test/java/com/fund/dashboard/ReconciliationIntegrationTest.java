package com.fund.dashboard;

import com.fund.dashboard.reconcile.ReconcileService;
import com.fund.dashboard.reconcile.ReconcileService.ReconcileSummary;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class ReconciliationIntegrationTest extends IntegrationTestBase {

    @Autowired
    private ReconcileService reconcileService;

    @Test
    void detectsReadModelDriftRecordsDiffsAndRepairsFromEventLogs() throws Exception {
        String user = "u_it_recon";
        String product = "F_IT_RECON";
        String order = "ord_it_recon";
        postJson("/api/v1/events/order-status",
                orderStatus("evt-recon-1", iso(0), user, order, "BUY", product, "500.00", "PURCHASE"));
        postJson("/api/v1/events/share-change",
                shareChange("evt-recon-share-1", iso(0), user, order, product, "BUY", "100.00"));
        postJson("/api/v1/events/nav", nav("evt-recon-nav-1", iso(10), product, "1.0000"));
        awaitDashboard(user, d -> d.path("holdings").size() == 1
                && "100.00".equals(d.path("holdings").get(0).path("shares").asText())
                && d.path("holdings").get(0).path("navAvailable").asBoolean()
                && "1.0000".equals(d.path("holdings").get(0).path("nav").asText())
                && "100.00".equals(d.path("totalHoldingAmount").asText())
                && d.path("recentOrders").size() == 1, 6000, "初始数据就绪（含净值）");

        jdbcTemplate.update("UPDATE holdings SET shares = 999.00 WHERE user_id = ? AND product_code = ?", user, product);
        jdbcTemplate.update("UPDATE orders SET status_code = 'CLOSED' WHERE order_id = ?", order);
        jdbcTemplate.update("UPDATE product_navs SET nav = 9.9999 WHERE product_code = ?", product);

        ReconcileSummary summary = reconcileService.auditAll();
        assertThat(summary.checkedTargets()).isGreaterThanOrEqualTo(3);
        assertThat(summary.diffsFixed()).isEqualTo(3);
        assertThat(queryDecimal("SELECT shares FROM holdings WHERE user_id = ? AND product_code = ?", user, product))
                .isEqualByComparingTo("100.00");
        assertThat(queryString("SELECT status_code FROM orders WHERE order_id = ?", order)).isEqualTo("PURCHASE");
        assertThat(queryDecimal("SELECT nav FROM product_navs WHERE product_code = ?", product))
                .isEqualByComparingTo("1.0000");
        assertThat(queryInt("SELECT COUNT(*) FROM reconciliation_diffs WHERE is_resolved = 1")).isEqualTo(3);
        assertThat(queryInt("SELECT COUNT(*) FROM reconciliation_diffs WHERE is_resolved = 0")).isZero();

        ReconcileSummary second = reconcileService.auditAll();
        assertThat(second.diffsFixed()).isZero();
    }
}
