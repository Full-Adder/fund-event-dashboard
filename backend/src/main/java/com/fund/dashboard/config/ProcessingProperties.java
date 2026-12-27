package com.fund.dashboard.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fund.processing")
@Data
public class ProcessingProperties {
    private long waitWindowMs = 500;
    private int stripes = 4;
    private int refreshRetryTimes = 3;
    private long refreshRetryDelayMs = 1000;
}
