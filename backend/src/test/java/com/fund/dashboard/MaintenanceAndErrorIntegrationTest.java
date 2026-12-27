package com.fund.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fund.dashboard.monitor.AlertMonitorService;
import com.fund.dashboard.retention.RetentionService;
import com.fund.dashboard.statusconfig.ConfigService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@ExtendWith(OutputCaptureExtension.class)
class MaintenanceAndErrorIntegrationTest extends IntegrationTestBase {

    @Autowired
    private RetentionService retentionService;
    @Autowired
    private AlertMonitorService alertMonitorService;
    @Autowired
    private ConfigService configService;

    @Test
    void retentionCleanupDeletesOnlyExpiredEventsAndSentOutbox() {
        LocalDateTime old = LocalDateTime.now().minusDays(200);
        LocalDateTime now = LocalDateTime.now();
        for (int i = 1; i <= 2; i++) {
            jdbcTemplate.update("INSERT INTO event_logs (event_id, event_type, event_time, user_id, order_id, product_code, payload, payload_hash, received_at, created_at, updated_at) VALUES (?, 'SHARE_CHANGE', ?, 'u_ret', 'o_ret', 'F_RET', '{}', ?, ?, ?, ?)",
                    "evt-ret-old-" + i, old, "hash-ret-old-" + i, old, old, old);
        }
        jdbcTemplate.update("INSERT INTO event_logs (event_id, event_type, event_time, user_id, order_id, product_code, payload, payload_hash, received_at, created_at, updated_at) VALUES ('evt-ret-new', 'SHARE_CHANGE', ?, 'u_ret', 'o_ret', 'F_RET', '{}', 'hash-ret-new', ?, ?, ?)",
                now, now, now, now);
        jdbcTemplate.update("INSERT INTO event_outbox_messages (event_id, event_type, partition_key, status, retry_count, next_attempt_at, sent_at, created_at, updated_at) VALUES ('evt-ret-out-sent-old', 'SHARE_CHANGE', 'u_ret|F_RET', 'SENT', 0, ?, ?, ?, ?)",
                old, old, old, old);
        // next_attempt_at 设为未来，避免 Outbox Relay 在测试期间把它投递并标记 SENT（否则会被一并清理）
        jdbcTemplate.update("INSERT INTO event_outbox_messages (event_id, event_type, partition_key, status, retry_count, next_attempt_at, sent_at, created_at, updated_at) VALUES ('evt-ret-out-pending-old', 'SHARE_CHANGE', 'u_ret|F_RET', 'PENDING', 3, ?, NULL, ?, ?)",
                now.plusDays(1), old, old);
        jdbcTemplate.update("INSERT INTO event_outbox_messages (event_id, event_type, partition_key, status, retry_count, next_attempt_at, sent_at, created_at, updated_at) VALUES ('evt-ret-out-sent-new', 'SHARE_CHANGE', 'u_ret|F_RET', 'SENT', 0, ?, ?, ?, ?)",
                now, now, now, now);

        RetentionService.CleanupResult result = retentionService.cleanupExpired();

        assertThat(result.deletedEvents()).isEqualTo(2);
        assertThat(result.deletedOutbox()).isEqualTo(1);
        assertThat(queryInt("SELECT COUNT(*) FROM event_logs WHERE event_id LIKE 'evt-ret-old-%'")).isZero();
        assertThat(queryInt("SELECT COUNT(*) FROM event_logs WHERE event_id = 'evt-ret-new'")).isEqualTo(1);
        assertThat(queryInt("SELECT COUNT(*) FROM event_outbox_messages WHERE event_id = 'evt-ret-out-sent-old'")).isZero();
        assertThat(queryInt("SELECT COUNT(*) FROM event_outbox_messages WHERE event_id = 'evt-ret-out-pending-old'")).isEqualTo(1);
        assertThat(queryInt("SELECT COUNT(*) FROM event_outbox_messages WHERE event_id = 'evt-ret-out-sent-new'")).isEqualTo(1);
    }

    @Test
    void alertMonitorLogsWarningsOnlyForStalePendingAndWaiting(CapturedOutput output) {
        LocalDateTime stale = LocalDateTime.now().minusHours(2);
        jdbcTemplate.update("INSERT INTO holdings (user_id, product_code, shares, pending_sell_count, oldest_pending_at) VALUES ('u_alert', 'F_ALERT', 0.00, 2, ?)", stale);
        jdbcTemplate.update("INSERT INTO orders (order_id, user_id, order_type, product_code, order_amount, status_code, status_effective_at, is_waiting, waiting_since) VALUES ('ord_alert', 'u_alert', 'BUY', 'F_ALERT', 100.00, 'PURCHASE', ?, 1, ?)", stale, stale);

        alertMonitorService.checkThresholds();

        String firstRun = output.getOut();
        long pendingAlerts = occurrences(firstRun, "ALERT 份额卖出挂起");
        long waitingAlerts = occurrences(firstRun, "ALERT 订单状态等待");
        assertThat(pendingAlerts).isEqualTo(1);
        assertThat(waitingAlerts).isEqualTo(1);
        assertThat(firstRun).contains("count=1");

        // 挂起/等待时间刷新到阈值内后不再告警
        LocalDateTime fresh = LocalDateTime.now();
        jdbcTemplate.update("UPDATE holdings SET oldest_pending_at = ? WHERE user_id = 'u_alert'", fresh);
        jdbcTemplate.update("UPDATE orders SET waiting_since = ? WHERE order_id = 'ord_alert'", fresh);
        alertMonitorService.checkThresholds();
        String secondRun = output.getOut();
        assertThat(occurrences(secondRun, "ALERT 份额卖出挂起")).isEqualTo(pendingAlerts);
        assertThat(occurrences(secondRun, "ALERT 订单状态等待")).isEqualTo(waitingAlerts);
    }

    private static long occurrences(String text, String token) {
        long count = 0;
        int idx = 0;
        while ((idx = text.indexOf(token, idx)) >= 0) {
            count++;
            idx += token.length();
        }
        return count;
    }

    @Test
    void globalErrorHandlingReturnsUnifiedEnvelope() throws Exception {
        MvcResult notFound = mockMvc.perform(get("/api/v1/no-such-resource")).andReturn();
        assertThat(notFound.getResponse().getStatus()).isEqualTo(404);
        JsonNode nf = json(notFound);
        assertThat(nf.path("code").asText()).isEqualTo("NOT_FOUND");
        assertThat(nf.path("message").asText()).isNotBlank();
        assertThat(nf.path("data").isNull()).isTrue();

        MvcResult methodNotAllowed = mockMvc.perform(get("/api/v1/events/order-status")).andReturn();
        assertThat(methodNotAllowed.getResponse().getStatus()).isEqualTo(405);
        assertThat(json(methodNotAllowed).path("code").asText()).isEqualTo("METHOD_NOT_ALLOWED");

        MvcResult malformed = mockMvc.perform(post("/api/v1/events/nav")
                .contentType(MediaType.APPLICATION_JSON).content("{not-json")).andReturn();
        assertThat(malformed.getResponse().getStatus()).isEqualTo(400);
        JsonNode bad = json(malformed);
        assertThat(bad.path("code").asText()).isEqualTo("INVALID_PARAM");
        assertThat(bad.path("data").isNull()).isTrue();
    }

    @Test
    void configServiceReadsDatabaseValuesAndFallsBackOnMissingOrInvalid() {
        assertThat(configService.getLong("event_retention_days", -1)).isEqualTo(180);
        assertThat(configService.getLong("it_missing_key", 42)).isEqualTo(42);
        try {
            jdbcTemplate.update("INSERT INTO sys_configs (config_key, config_value, description) VALUES ('it_cfg_valid', ' 17 ', 'test'), ('it_cfg_blank', '', 'test'), ('it_cfg_invalid', 'abc', 'test')");
            assertThat(configService.getLong("it_cfg_valid", -1)).isEqualTo(17);
            assertThat(configService.getLong("it_cfg_blank", 8)).isEqualTo(8);
            assertThat(configService.getLong("it_cfg_invalid", 9)).isEqualTo(9);
        } finally {
            jdbcTemplate.update("DELETE FROM sys_configs WHERE config_key LIKE 'it_cfg_%'");
        }
    }
}
