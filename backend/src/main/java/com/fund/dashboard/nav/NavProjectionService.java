package com.fund.dashboard.nav;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fund.dashboard.common.Decimals;
import com.fund.dashboard.common.event.NavEventRequest;
import com.fund.dashboard.eventstore.entity.EventLog;
import com.fund.dashboard.eventstore.mapper.EventLogMapper;
import com.fund.dashboard.nav.entity.ProductNav;
import com.fund.dashboard.nav.mapper.ProductNavMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class NavProjectionService {

    private final EventLogMapper eventLogMapper;
    private final ProductNavMapper productNavMapper;
    private final ObjectMapper objectMapper;

    public NavProjectionService(EventLogMapper eventLogMapper, ProductNavMapper productNavMapper,
                                ObjectMapper objectMapper) {
        this.eventLogMapper = eventLogMapper;
        this.productNavMapper = productNavMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 取该产品 (event_time, event_id) 最大的净值事件，覆盖最新净值读模型；更晚到达的旧净值不会覆盖新值。
     */
    @Transactional
    public ProductNav rebuildNav(String productCode) {
        EventLog latest = eventLogMapper.selectLatestNavEvent(productCode);
        if (latest == null) {
            return null;
        }
        NavEventRequest payload = readPayload(latest);
        BigDecimal nav = Decimals.parsePositive(payload.nav(), "nav", 4);
        productNavMapper.upsert(productCode, nav, latest.getEventTime(), latest.getEventId());
        ProductNav result = new ProductNav();
        result.setProductCode(productCode);
        result.setNav(nav);
        result.setNavTime(latest.getEventTime());
        result.setLatestEventId(latest.getEventId());
        return result;
    }

    private NavEventRequest readPayload(EventLog event) {
        try {
            return objectMapper.readValue(event.getPayload(), NavEventRequest.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("净值事件报文解析失败: " + event.getEventId(), ex);
        }
    }
}
