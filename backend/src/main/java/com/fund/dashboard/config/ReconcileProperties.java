package com.fund.dashboard.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fund.reconcile")
@Data
public class ReconcileProperties {
    private long intervalMs = 300000;
    private long initialDelayMs = 60000;
}
