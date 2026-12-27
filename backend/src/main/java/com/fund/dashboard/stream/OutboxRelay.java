package com.fund.dashboard.stream;

import com.fund.dashboard.common.TimeUtil;
import com.fund.dashboard.common.event.EventMessage;
import com.fund.dashboard.config.OutboxProperties;
import com.fund.dashboard.eventstore.entity.EventOutboxMessage;
import com.fund.dashboard.eventstore.mapper.EventOutboxMessageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/** Outbox Relay：批量拉取 PENDING 事件并投递；失败按指数退避重试，at-least-once 语义。 */
@Component
@Profile({"local", "worker"})
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final EventOutboxMessageMapper outboxMapper;
    private final EventTransport eventTransport;
    private final OutboxProperties outboxProperties;

    public OutboxRelay(EventOutboxMessageMapper outboxMapper, EventTransport eventTransport,
                       OutboxProperties outboxProperties) {
        this.outboxMapper = outboxMapper;
        this.eventTransport = eventTransport;
        this.outboxProperties = outboxProperties;
    }

    @Scheduled(fixedDelayString = "${fund.outbox.poll-interval-ms:100}")
    public void relay() {
        LocalDateTime now = TimeUtil.now();
        List<EventOutboxMessage> pending = outboxMapper.selectPending(now, outboxProperties.getBatchSize());
        for (EventOutboxMessage message : pending) {
            try {
                eventTransport.publish(new EventMessage(message.getEventId(), message.getEventType(),
                        message.getPartitionKey()));
                outboxMapper.markSent(message.getId(), TimeUtil.now());
            } catch (Exception ex) {
                int retryCount = (message.getRetryCount() == null ? 0 : message.getRetryCount()) + 1;
                long delayMs = Math.min(outboxProperties.getMaxRetryDelayMs(),
                        outboxProperties.getBaseRetryDelayMs() * (1L << Math.min(retryCount - 1, 10)));
                outboxMapper.markRetry(message.getId(), retryCount, TimeUtil.now().plusNanos(delayMs * 1_000_000L));
                if (retryCount >= outboxProperties.getMaxRetries()) {
                    log.error("Outbox 投递连续失败: eventId={}, retryCount={}, reason={}", message.getEventId(),
                            retryCount, ex.getMessage());
                } else {
                    log.warn("Outbox 投递失败，稍后重试: eventId={}, retryCount={}, delayMs={}, reason={}",
                            message.getEventId(), retryCount, delayMs, ex.getMessage());
                }
            }
        }
    }
}
