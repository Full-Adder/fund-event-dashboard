package com.fund.dashboard.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fund.cache")
@Data
public class CacheProperties {
    private long userSnapshotTtlSeconds = 60;
    private long delayedDoubleDeleteMs = 500;
}
