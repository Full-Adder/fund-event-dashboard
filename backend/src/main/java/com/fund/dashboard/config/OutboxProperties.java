package com.fund.dashboard.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fund.outbox")
@Data
public class OutboxProperties {
    private int batchSize = 200;
    private int maxRetries = 30;
    private long baseRetryDelayMs = 500;
    private long maxRetryDelayMs = 30000;
}
