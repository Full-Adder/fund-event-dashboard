package com.fund.dashboard.ingest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fund.dashboard.common.BusinessException;
import com.fund.dashboard.common.EventPayloadHasher;
import com.fund.dashboard.common.TimeUtil;
import com.fund.dashboard.common.event.EventType;
import com.fund.dashboard.common.event.NavEventRequest;
import com.fund.dashboard.common.event.OrderStatusEventRequest;
import com.fund.dashboard.common.event.ShareChangeEventRequest;
import com.fund.dashboard.eventstore.entity.EventLog;
import com.fund.dashboard.eventstore.entity.EventOutboxMessage;
import com.fund.dashboard.eventstore.mapper.EventLogMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class EventIngestService {

    private final EventLogMapper eventLogMapper;
    private final EventStoreWriter eventStoreWriter;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    public EventIngestService(EventLogMapper eventLogMapper, EventStoreWriter eventStoreWriter,
                              ObjectMapper objectMapper, MeterRegistry meterRegistry) {
        this.eventLogMapper = eventLogMapper;
        this.eventStoreWriter = eventStoreWriter;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
    }

    public IngestReceipt ingestOrderStatus(OrderStatusEventRequest request) {
        EventValidator.validateOrderStatus(request);
        return ingest(EventType.ORDER_STATUS, request, request.eventId(), request.eventTime(), request.userId(),
                request.orderId(), request.productCode());
    }

    public IngestReceipt ingestShareChange(ShareChangeEventRequest request) {
        EventValidator.validateShareChange(request);
        return ingest(EventType.SHARE_CHANGE, request, request.eventId(), request.eventTime(), request.userId(),
                request.orderId(), request.productCode());
    }

    public IngestReceipt ingestNav(NavEventRequest request) {
        EventValidator.validateNav(request);
        return ingest(EventType.NAV, request, request.eventId(), request.eventTime(), null, null, request.productCode());
    }

    private IngestReceipt ingest(EventType type, Object request, String eventId, String eventTime, String userId,
                                 String orderId, String productCode) {
        LocalDateTime eventTimeValue = TimeUtil.parseEventTime(eventTime);
        String canonicalPayload;
        try {
            canonicalPayload = objectMapper.writeValueAsString(request);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("事件报文序列化失败", ex);
        }
        String payloadHash = EventPayloadHasher.sha256Hex(type.name() + "|" + canonicalPayload);
        String partitionKey = switch (type) {
            case ORDER_STATUS -> orderId;
            case SHARE_CHANGE -> userId + "|" + productCode;
            case NAV -> productCode;
        };

        EventLog existing = eventLogMapper.selectByEventId(eventId);
        if (existing != null) {
            return resolveExisting(type, existing, payloadHash);
        }

        LocalDateTime now = TimeUtil.now();
        EventLog eventLog = new EventLog();
        eventLog.setEventId(eventId);
        eventLog.setEventType(type.name());
        eventLog.setEventTime(eventTimeValue);
        eventLog.setUserId(userId);
        eventLog.setOrderId(orderId);
        eventLog.setProductCode(productCode);
        eventLog.setPayload(canonicalPayload);
        eventLog.setPayloadHash(payloadHash);
        eventLog.setReceivedAt(now);

        EventOutboxMessage outbox = new EventOutboxMessage();
        outbox.setEventId(eventId);
        outbox.setEventType(type.name());
        outbox.setPartitionKey(partitionKey);
        outbox.setStatus("PENDING");
        outbox.setRetryCount(0);
        outbox.setNextAttemptAt(now);

        try {
            eventStoreWriter.writeNew(eventLog, outbox);
        } catch (DataIntegrityViolationException ex) {
            // 并发重复提交：唯一索引兜底，回读已有事件判定重复或冲突
            EventLog concurrent = eventLogMapper.selectByEventId(eventId);
            if (concurrent != null) {
                return resolveExisting(type, concurrent, payloadHash);
            }
            throw ex;
        }
        meterRegistry.counter("fund.ingest.events", "type", type.name(), "result", "accepted").increment();
        return new IngestReceipt(eventId, false, TimeUtil.format(now));
    }

    private IngestReceipt resolveExisting(EventType type, EventLog existing, String payloadHash) {
        if (!existing.getPayloadHash().equals(payloadHash)) {
            meterRegistry.counter("fund.ingest.events", "type", type.name(), "result", "conflict").increment();
            throw BusinessException.conflict("eventId 已存在且报文内容不一致");
        }
        meterRegistry.counter("fund.ingest.events", "type", type.name(), "result", "duplicate").increment();
        return new IngestReceipt(existing.getEventId(), true, TimeUtil.format(existing.getReceivedAt()));
    }

    public record IngestReceipt(String eventId, boolean duplicate, String receivedAt) {
    }
}
