package com.fund.dashboard.stream;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.EnableKafka;

@Configuration
@EnableKafka
@Profile({"local", "worker"})
@ConditionalOnProperty(name = "fund.transport", havingValue = "kafka")
public class KafkaMessagingConfig {
}
