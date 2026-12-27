package com.fund.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class EventFlowIntegrationTest extends IntegrationTestBase {

    @Test
    void buyFlow_isIdempotentValidatedAndVisibleOnDashboardWithCacheInvalidation() throws Exception {
        String user = "u_it_flow";
        String order = "ord_it_flow";
        String product = "F_IT_FLOW";

        MvcResult first = postJson("/api/v1/events/order-status",
                orderStatus("evt-flow-1", iso(0), user, order, "BUY", product, "25000.00", "PURCHASE"));
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        JsonNode firstBody = json(first);
        assertThat(firstBody.path("code").asText()).isEqualTo("OK");
        assertThat(firstBody.path("data").path("duplicate").asBoolean()).isFalse();
        assertThat(firstBody.path("data").path("eventId").asText()).isEqualTo("evt-flow-1");
        assertThat(firstBody.path("data").path("receivedAt").asText()).isNotBlank();

        postJson("/api/v1/events/order-status",
                orderStatus("evt-flow-2", iso(1), user, order, "BUY", product, "25000.00", "PAYING"));
        postJson("/api/v1/events/order-status",
                orderStatus("evt-flow-3", iso(2), user, order, "BUY", product, "25000.00", "PAY_SUCCESS"));
        postJson("/api/v1/events/order-status",
                orderStatus("evt-flow-4", iso(3), user, order, "BUY", product, "25000.00", "BUY_CONFIRMED"));
        postJson("/api/v1/events/share-change",
                shareChange("evt-flow-sh-1", iso(0), user, order, product, "BUY", "1000.00"));
        postJson("/api/v1/events/nav", nav("evt-flow-nav-1", iso(3600), product, "1.2345"));

        JsonNode data = awaitDashboard(user, d -> d.path("recentOrders").size() == 1
                && "BUY_CONFIRMED".equals(d.path("recentOrders").get(0).path("statusCode").asText())
                && d.path("holdings").size() == 1
                && "1000.00".equals(d.path("holdings").get(0).path("shares").asText())
                && "1.2345".equals(d.path("holdings").get(0).path("nav").asText())
                && d.path("holdings").get(0).path("navAvailable").asBoolean(), 6000, "买入流程看板收敛");

        JsonNode orderView = data.path("recentOrders").get(0);
        assertThat(orderView.path("orderId").asText()).isEqualTo(order);
        assertThat(orderView.path("orderType").asText()).isEqualTo("BUY");
        assertThat(orderView.path("productCode").asText()).isEqualTo(product);
        assertThat(orderView.path("orderAmount").asText()).isEqualTo("25000.00");
        assertThat(orderView.path("statusName").asText()).isEqualTo("买入确认");
        assertThat(orderView.path("updatedAt").asText()).isEqualTo("2026-12-27T10:00:03.000+08:00");

        JsonNode holding = data.path("holdings").get(0);
        assertThat(holding.path("productCode").asText()).isEqualTo(product);
        assertThat(holding.path("holdingAmount").asText()).isEqualTo("1234.50");
        assertThat(holding.path("navTime").asText()).isEqualTo("2026-12-27T11:00:00.000+08:00");
        assertThat(data.path("totalHoldingAmount").asText()).isEqualTo("1234.50");
        assertThat(data.path("dataUpdatedAt").isNull()).isFalse();

        // 幂等：同一 eventId 且报文一致 → duplicate=true，不重复生效
        MvcResult duplicate = postJson("/api/v1/events/order-status",
                orderStatus("evt-flow-1", iso(0), user, order, "BUY", product, "25000.00", "PURCHASE"));
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(duplicate).path("data").path("duplicate").asBoolean()).isTrue();

        // 冲突：同一 eventId 但报文不同 → 409 EVENT_ID_CONFLICT
        MvcResult conflict = postJson("/api/v1/events/order-status",
                orderStatus("evt-flow-1", iso(0), user, order, "BUY", product, "25000.00", "PAYING"));
        assertThat(conflict.getResponse().getStatus()).isEqualTo(409);
        assertThat(json(conflict).path("code").asText()).isEqualTo("EVENT_ID_CONFLICT");
        assertThat(json(conflict).path("data").isNull()).isTrue();

        // 参数错误：非法枚举 → 400 UNSUPPORTED_VALUE；缺少 eventId → 400 INVALID_PARAM
        MvcResult unsupported = postJson("/api/v1/events/share-change",
                shareChange("evt-flow-bad-1", iso(5), user, order, product, "HOLD", "10.00"));
        assertThat(unsupported.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(unsupported).path("code").asText()).isEqualTo("UNSUPPORTED_VALUE");
        MvcResult missing = postJson("/api/v1/events/nav", nav(null, iso(5), product, "1.0000"));
        assertThat(missing.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(missing).path("code").asText()).isEqualTo("INVALID_PARAM");

        // 未知用户 → 200 空看板；非法 userId → 400 INVALID_PARAM
        JsonNode empty = getDashboardRoot("u_not_exist").path("data");
        assertThat(empty.path("recentOrders").size()).isZero();
        assertThat(empty.path("holdings").size()).isZero();
        assertThat(empty.path("totalHoldingAmount").asText()).isEqualTo("0.00");
        assertThat(empty.path("dataUpdatedAt").isNull()).isTrue();
        MvcResult badUser = mockMvc.perform(get("/api/v1/dashboard/{userId}/getKanBan", "bad@id")).andReturn();
        assertThat(badUser.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(badUser).path("code").asText()).isEqualTo("INVALID_PARAM");

        // 缓存已生效后再次读取（上面已 GET 过）；再发份额事件，验证主动失效能看到新值
        postJson("/api/v1/events/share-change",
                shareChange("evt-flow-sh-2", iso(10), user, order, product, "BUY", "500.00"));
        JsonNode updated = awaitDashboard(user, d -> d.path("holdings").size() == 1
                && "1500.00".equals(d.path("holdings").get(0).path("shares").asText())
                && "1851.75".equals(d.path("totalHoldingAmount").asText()), 6000, "缓存失效后看到新增份额");
        assertThat(updated.path("holdings").get(0).path("holdingAmount").asText()).isEqualTo("1851.75");
    }

    @Test
    void sellBeforeBuyIsPendingThenRecoveredWithoutNegativeShares() throws Exception {
        String user = "u_it_sell";
        String product = "F_IT_SELL";

        postJson("/api/v1/events/share-change",
                shareChange("evt-sell-1", iso(10), user, "ord_it_sell_1", product, "SELL", "50.00"));
        awaitTrue(() -> queryInt("SELECT pending_sell_count FROM holdings WHERE user_id = ? AND product_code = ?",
                user, product) == 1, 6000, "卖出先到应挂起");
        assertThat(queryDecimal("SELECT shares FROM holdings WHERE user_id = ? AND product_code = ?", user, product))
                .isEqualByComparingTo("0.00");

        JsonNode beforeBuy = getDashboardRoot(user).path("data");
        assertThat(beforeBuy.path("holdings").size()).isZero();

        postJson("/api/v1/events/share-change",
                shareChange("evt-buy-1", iso(0), user, "ord_it_sell_2", product, "BUY", "100.00"));
        JsonNode recovered = awaitDashboard(user, d -> d.path("holdings").size() == 1
                && "50.00".equals(d.path("holdings").get(0).path("shares").asText()), 6000, "买入到达后补处理卖出");
        assertThat(recovered.path("holdings").get(0).path("navAvailable").asBoolean()).isFalse();
        assertThat(recovered.path("totalHoldingAmount").asText()).isEqualTo("0.00");
        awaitTrue(() -> queryInt("SELECT pending_sell_count FROM holdings WHERE user_id = ? AND product_code = ?",
                user, product) == 0, 6000, "补处理后挂起清零");
    }

    @Test
    void orderStatusGapWaitsAndResumesAndUnknownStatusIsDisplayed() throws Exception {
        String user = "u_it_gap";
        String order = "ord_it_gap";
        String product = "F_IT_GAP";

        postJson("/api/v1/events/order-status",
                orderStatus("evt-gap-1", iso(0), user, order, "BUY", product, "100.00", "PURCHASE"));
        postJson("/api/v1/events/order-status",
                orderStatus("evt-gap-3", iso(20), user, order, "BUY", product, "100.00", "PAY_SUCCESS"));
        awaitTrue(() -> queryInt("SELECT is_waiting FROM orders WHERE order_id = ?", order) == 1
                && "PURCHASE".equals(queryString("SELECT status_code FROM orders WHERE order_id = ?", order)),
                6000, "缺失中间状态时应等待且保持最近生效状态");
        JsonNode waitingView = getDashboardRoot(user).path("data");
        assertThat(waitingView.path("recentOrders").get(0).path("statusCode").asText()).isEqualTo("PURCHASE");

        postJson("/api/v1/events/order-status",
                orderStatus("evt-gap-2", iso(10), user, order, "BUY", product, "100.00", "PAYING"));
        JsonNode resumed = awaitDashboard(user, d -> d.path("recentOrders").size() == 1
                && "PAY_SUCCESS".equals(d.path("recentOrders").get(0).path("statusCode").asText()), 6000,
                "补齐中间事件后继续回放");
        assertThat(resumed.path("recentOrders").get(0).path("statusName").asText()).isEqualTo("支付成功");
        awaitTrue(() -> queryInt("SELECT is_waiting FROM orders WHERE order_id = ?", order) == 0, 6000,
                "补齐后不再等待");

        postJson("/api/v1/events/order-status",
                orderStatus("evt-gap-4", iso(30), user, order, "BUY", product, "100.00", "BUY_CONFIRMED"));
        awaitDashboard(user, d -> d.path("recentOrders").size() == 1
                && "BUY_CONFIRMED".equals(d.path("recentOrders").get(0).path("statusCode").asText()), 6000,
                "继续流转到买入确认");

        // 未知状态：原样接受并展示（R-13）
        String unknownOrder = "ord_it_unknown";
        MvcResult unknownAccepted = postJson("/api/v1/events/order-status",
                orderStatus("evt-unknown-1", iso(100), user, unknownOrder, "BUY", product, "100.00",
                        "WAIT_SHARE_CONFIRM"));
        assertThat(unknownAccepted.getResponse().getStatus()).isEqualTo(200);
        JsonNode withUnknown = awaitDashboard(user, d -> d.path("recentOrders").size() == 2
                && unknownOrder.equals(d.path("recentOrders").get(0).path("orderId").asText()), 6000,
                "未知状态订单展示");
        assertThat(withUnknown.path("recentOrders").get(0).path("statusCode").asText()).isEqualTo("WAIT_SHARE_CONFIRM");
        assertThat(withUnknown.path("recentOrders").get(0).path("statusName").asText()).isEqualTo("WAIT_SHARE_CONFIRM");
    }

    @Test
    void lateOldNavDoesNotOverrideNewerNav() throws Exception {
        String user = "u_it_nav";
        String product = "F_IT_NAV";
        postJson("/api/v1/events/share-change",
                shareChange("evt-nav-share-1", iso(0), user, "ord_it_nav", product, "BUY", "10.00"));
        postJson("/api/v1/events/nav", nav("evt-nav-new", iso(100), product, "2.0000"));
        awaitDashboard(user, d -> d.path("holdings").size() == 1
                && "2.0000".equals(d.path("holdings").get(0).path("nav").asText())
                && "20.00".equals(d.path("holdings").get(0).path("holdingAmount").asText()), 6000, "最新净值生效");

        postJson("/api/v1/events/nav", nav("evt-nav-old", iso(50), product, "1.0000"));
        awaitTrue(() -> "SENT".equals(queryString("SELECT status FROM event_outbox_messages WHERE event_id = ?",
                "evt-nav-old")), 6000, "旧净值事件已投递");
        Thread.sleep(400);
        JsonNode data = getDashboardRoot(user).path("data");
        assertThat(data.path("holdings").get(0).path("nav").asText()).isEqualTo("2.0000");
        assertThat(data.path("holdings").get(0).path("holdingAmount").asText()).isEqualTo("20.00");
        assertThat(queryString("SELECT latest_event_id FROM product_navs WHERE product_code = ?", product))
                .isEqualTo("evt-nav-new");
    }

    @Test
    void partialNoNavIsExcludedFromTotalAndHoldingsSortedByProduct() throws Exception {
        String user = "u_it_nonav";
        postJson("/api/v1/events/share-change",
                shareChange("evt-nonav-a", iso(0), user, "ord_it_nonav_a", "F_IT_6A", "BUY", "10.00"));
        postJson("/api/v1/events/share-change",
                shareChange("evt-nonav-b", iso(1), user, "ord_it_nonav_b", "F_IT_6B", "BUY", "500.00"));
        postJson("/api/v1/events/share-change",
                shareChange("evt-nonav-c", iso(2), user, "ord_it_nonav_c", "F_IT_6C", "BUY", "2.00"));
        postJson("/api/v1/events/nav", nav("evt-nonav-nav-a", iso(10), "F_IT_6A", "1.5000"));
        postJson("/api/v1/events/nav", nav("evt-nonav-nav-c", iso(10), "F_IT_6C", "2.0000"));

        JsonNode data = awaitDashboard(user, d -> d.path("holdings").size() == 3
                && "19.00".equals(d.path("totalHoldingAmount").asText()), 6000, "部分无净值产品与合计");
        assertThat(data.path("holdings").get(0).path("productCode").asText()).isEqualTo("F_IT_6A");
        assertThat(data.path("holdings").get(1).path("productCode").asText()).isEqualTo("F_IT_6B");
        assertThat(data.path("holdings").get(2).path("productCode").asText()).isEqualTo("F_IT_6C");
        JsonNode missingNav = data.path("holdings").get(1);
        assertThat(missingNav.path("navAvailable").asBoolean()).isFalse();
        assertThat(missingNav.path("nav").isNull()).isTrue();
        assertThat(missingNav.path("navTime").isNull()).isTrue();
        assertThat(missingNav.path("holdingAmount").isNull()).isTrue();
        assertThat(missingNav.path("shares").asText()).isEqualTo("500.00");
        assertThat(data.path("holdings").get(0).path("holdingAmount").asText()).isEqualTo("15.00");
        assertThat(data.path("holdings").get(2).path("holdingAmount").asText()).isEqualTo("4.00");
    }
}
