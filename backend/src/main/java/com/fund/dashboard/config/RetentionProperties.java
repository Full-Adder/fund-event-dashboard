package com.fund.dashboard.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fund.retention")
@Data
public class RetentionProperties {
    private long intervalMs = 3600000;
    private long initialDelayMs = 600000;
    private int batchSize = 1000;
}
