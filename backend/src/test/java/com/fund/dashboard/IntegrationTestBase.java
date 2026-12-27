package com.fund.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(properties = {
        "fund.processing.wait-window-ms=60",
        "fund.processing.stripes=2",
        "fund.outbox.poll-interval-ms=20",
        "fund.cache.delayed-double-delete-ms=50",
        "fund.reconcile.initial-delay-ms=3600000",
        "fund.monitor.initial-delay-ms=3600000",
        "fund.retention.initial-delay-ms=3600000"
})
public abstract class IntegrationTestBase {

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected JdbcTemplate jdbcTemplate;
    @Autowired
    protected StringRedisTemplate redis;

    @org.junit.jupiter.api.BeforeEach
    void resetState() {
        jdbcTemplate.update("DELETE FROM event_logs");
        jdbcTemplate.update("DELETE FROM event_outbox_messages");
        jdbcTemplate.update("DELETE FROM orders");
        jdbcTemplate.update("DELETE FROM holdings");
        jdbcTemplate.update("DELETE FROM user_dashboards");
        jdbcTemplate.update("DELETE FROM product_navs");
        jdbcTemplate.update("DELETE FROM reconciliation_diffs");
        Set<String> keys = redis.keys("fund:*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    protected static String iso(int secondsFromBase) {
        return OffsetDateTime.parse("2026-12-27T10:00:00+08:00").plusSeconds(secondsFromBase)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX"));
    }

    protected static Map<String, Object> orderStatus(String eventId, String eventTime, String userId, String orderId,
                                                      String orderType, String productCode, String orderAmount,
                                                      String toStatus) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("eventTime", eventTime);
        body.put("userId", userId);
        body.put("orderId", orderId);
        body.put("orderType", orderType);
        body.put("productCode", productCode);
        body.put("orderAmount", orderAmount);
        body.put("toStatus", toStatus);
        return body;
    }

    protected static Map<String, Object> shareChange(String eventId, String eventTime, String userId, String orderId,
                                                     String productCode, String direction, String shares) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("eventTime", eventTime);
        body.put("userId", userId);
        body.put("orderId", orderId);
        body.put("productCode", productCode);
        body.put("direction", direction);
        body.put("shares", shares);
        return body;
    }

    protected static Map<String, Object> nav(String eventId, String eventTime, String productCode, String nav) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("eventTime", eventTime);
        body.put("productCode", productCode);
        body.put("nav", nav);
        return body;
    }

    protected MvcResult postJson(String path, Object body) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(body))).andReturn();
    }

    protected JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected JsonNode getDashboardRoot(String userId) throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/dashboard/{userId}/getKanBan", userId))
                .andReturn();
        assertEquals(200, result.getResponse().getStatus(), "看板查询应返回 200，实际响应=" + result.getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
        return json(result);
    }

    protected JsonNode awaitDashboard(String userId, Predicate<JsonNode> predicate, long timeoutMs, String description)
            throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            last = getDashboardRoot(userId).path("data");
            if (predicate.test(last)) {
                return last;
            }
            Thread.sleep(40);
        }
        fail("等待看板状态超时: " + description + ", last=" + last);
        return last;
    }

    protected void awaitTrue(BooleanSupplier condition, long timeoutMs, String description) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(40);
        }
        fail("等待条件超时: " + description);
    }

    protected int queryInt(String sql, Object... args) {
        List<Integer> list = jdbcTemplate.query(sql, (rs, rowNum) -> rs.getInt(1), args);
        return list.isEmpty() ? 0 : list.get(0);
    }

    protected String queryString(String sql, Object... args) {
        List<String> list = jdbcTemplate.query(sql, (rs, rowNum) -> rs.getString(1), args);
        return list.isEmpty() ? null : list.get(0);
    }

    protected BigDecimal queryDecimal(String sql, Object... args) {
        List<BigDecimal> list = jdbcTemplate.query(sql, (rs, rowNum) -> rs.getBigDecimal(1), args);
        return list.isEmpty() ? null : list.get(0);
    }
}
