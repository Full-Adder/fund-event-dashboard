package com.fund.dashboard.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fund.monitor")
@Data
public class MonitorProperties {
    private long intervalMs = 60000;
    private long initialDelayMs = 30000;
}
