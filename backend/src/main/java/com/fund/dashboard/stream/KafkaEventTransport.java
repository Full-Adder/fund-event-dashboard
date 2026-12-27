package com.fund.dashboard.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fund.dashboard.common.event.EventMessage;
import com.fund.dashboard.common.event.EventType;
import com.fund.dashboard.config.KafkaTopicProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name = "fund.transport", havingValue = "kafka")
public class KafkaEventTransport implements EventTransport {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final KafkaTopicProperties topicProperties;

    public KafkaEventTransport(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper,
                               KafkaTopicProperties topicProperties) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.topicProperties = topicProperties;
    }

    @Override
    public void publish(EventMessage message) {
        String topic = topicProperties.topicFor(EventType.valueOf(message.eventType()));
        try {
            String payload = objectMapper.writeValueAsString(message);
            kafkaTemplate.send(topic, message.partitionKey(), payload).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Kafka 投递被中断: eventId=" + message.eventId(), ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Kafka 投递失败: eventId=" + message.eventId(), ex);
        }
    }
}
