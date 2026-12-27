package com.fund.dashboard.config;

import com.fund.dashboard.common.event.EventType;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "fund.kafka.topics")
public class KafkaTopicProperties {
    private String orderStatus = "fund.order-status.v1";
    private String shareChange = "fund.share-change.v1";
    private String nav = "fund.nav.v1";

    public String topicFor(EventType eventType) {
        return switch (eventType) {
            case ORDER_STATUS -> orderStatus;
            case SHARE_CHANGE -> shareChange;
            case NAV -> nav;
        };
    }
}
