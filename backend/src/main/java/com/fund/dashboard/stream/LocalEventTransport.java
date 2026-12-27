package com.fund.dashboard.stream;

import com.fund.dashboard.common.event.EventMessage;
import com.fund.dashboard.common.event.EventType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile({"local", "worker"})
@ConditionalOnProperty(name = "fund.transport", havingValue = "local", matchIfMissing = true)
public class LocalEventTransport implements EventTransport {

    private final ProcessingService processingService;

    public LocalEventTransport(ProcessingService processingService) {
        this.processingService = processingService;
    }

    @Override
    public void publish(EventMessage message) {
        processingService.scheduleRefresh(EventType.valueOf(message.eventType()), message.partitionKey());
    }
}
