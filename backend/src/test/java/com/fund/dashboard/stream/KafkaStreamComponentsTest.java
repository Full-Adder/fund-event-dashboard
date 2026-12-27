package com.fund.dashboard.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fund.dashboard.common.event.EventMessage;
import com.fund.dashboard.common.event.EventType;
import com.fund.dashboard.config.KafkaTopicProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaStreamComponentsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void topicPropertiesMapEventTypeToTopic() {
        KafkaTopicProperties props = new KafkaTopicProperties();
        assertThat(props.topicFor(EventType.ORDER_STATUS)).isEqualTo("fund.order-status.v1");
        assertThat(props.topicFor(EventType.SHARE_CHANGE)).isEqualTo("fund.share-change.v1");
        assertThat(props.topicFor(EventType.NAV)).isEqualTo("fund.nav.v1");
    }

    @Test
    @SuppressWarnings("unchecked")
    void transportSendsToTopicWithPartitionKeyAsRecordKey() throws Exception {
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(template.send(anyString(), anyString(), anyString())).thenReturn(CompletableFuture.completedFuture(null));
        KafkaEventTransport transport = new KafkaEventTransport(template, objectMapper, new KafkaTopicProperties());
        EventMessage message = new EventMessage("evt-k-1", "SHARE_CHANGE", "u_k1|F_K1");

        transport.publish(message);

        verify(template).send("fund.share-change.v1", "u_k1|F_K1", objectMapper.writeValueAsString(message));
    }

    @Test
    @SuppressWarnings("unchecked")
    void transportWrapsSendFailureAsIllegalState() {
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(template.send(anyString(), anyString(), anyString())).thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));
        KafkaEventTransport transport = new KafkaEventTransport(template, objectMapper, new KafkaTopicProperties());
        EventMessage message = new EventMessage("evt-k-2", "NAV", "F_K1");

        assertThatThrownBy(() -> transport.publish(message))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Kafka 投递失败");
    }

    @Test
    void consumerDecodesMessageAndSchedulesRefreshByPartitionKey() throws Exception {
        ProcessingService processing = mock(ProcessingService.class);
        KafkaEventConsumer consumer = new KafkaEventConsumer(objectMapper, processing);
        String payload = objectMapper.writeValueAsString(new EventMessage("evt-k-3", "ORDER_STATUS", "ord_k3"));
        ConsumerRecord<String, String> record = new ConsumerRecord<>("fund.order-status.v1", 0, 0L, "ord_k3", payload);

        consumer.onMessage(record);

        verify(processing).scheduleRefresh(EventType.ORDER_STATUS, "ord_k3");
    }

    @Test
    void consumerRejectsMalformedMessageForRetryOrDlqHandling() {
        ProcessingService processing = mock(ProcessingService.class);
        KafkaEventConsumer consumer = new KafkaEventConsumer(objectMapper, processing);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("fund.nav.v1", 0, 1L, "F_K1", "{broken");

        assertThatThrownBy(() -> consumer.onMessage(record))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Kafka 消息处理失败");
        verify(processing, never()).scheduleRefresh(org.mockito.ArgumentMatchers.any(), anyString());
    }
}
