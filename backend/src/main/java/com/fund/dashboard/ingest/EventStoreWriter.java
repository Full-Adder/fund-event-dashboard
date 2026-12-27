package com.fund.dashboard.ingest;

import com.fund.dashboard.eventstore.entity.EventLog;
import com.fund.dashboard.eventstore.entity.EventOutboxMessage;
import com.fund.dashboard.eventstore.mapper.EventLogMapper;
import com.fund.dashboard.eventstore.mapper.EventOutboxMessageMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventStoreWriter {

    private final EventLogMapper eventLogMapper;
    private final EventOutboxMessageMapper outboxMapper;

    public EventStoreWriter(EventLogMapper eventLogMapper, EventOutboxMessageMapper outboxMapper) {
        this.eventLogMapper = eventLogMapper;
        this.outboxMapper = outboxMapper;
    }

    /** 事件明细与 Outbox 必须在同一事务内写入，保证不丢事件、不出现双写不一致。 */
    @Transactional
    public void writeNew(EventLog eventLog, EventOutboxMessage outbox) {
        eventLogMapper.insert(eventLog);
        outboxMapper.insert(outbox);
    }
}
