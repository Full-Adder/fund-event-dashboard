package com.fund.dashboard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan("com.fund.dashboard.config")
public class FundDashboardApplication {
    public static void main(String[] args) {
        SpringApplication.run(FundDashboardApplication.class, args);
    }
}
