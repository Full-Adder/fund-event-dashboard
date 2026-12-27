package com.fund.dashboard.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fund.dashboard.common.event.EventMessage;
import com.fund.dashboard.common.event.EventType;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@Profile({"local", "worker"})
@ConditionalOnProperty(name = "fund.transport", havingValue = "kafka")
public class KafkaEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(KafkaEventConsumer.class);

    private final ObjectMapper objectMapper;
    private final ProcessingService processingService;

    public KafkaEventConsumer(ObjectMapper objectMapper, ProcessingService processingService) {
        this.objectMapper = objectMapper;
        this.processingService = processingService;
    }

    @KafkaListener(topics = {"${fund.kafka.topics.order-status}", "${fund.kafka.topics.share-change}", "${fund.kafka.topics.nav}"},
            groupId = "${fund.kafka.consumer-group:fund-worker}")
    public void onMessage(ConsumerRecord<String, String> record) {
        try {
            EventMessage message = objectMapper.readValue(record.value(), EventMessage.class);
            processingService.scheduleRefresh(EventType.valueOf(message.eventType()), message.partitionKey());
        } catch (Exception ex) {
            log.error("Kafka 消息处理失败: topic={}, partition={}, offset={}", record.topic(), record.partition(),
                    record.offset(), ex);
            throw new IllegalStateException("Kafka 消息处理失败", ex);
        }
    }
}
