package com.fund.dashboard.retention;

import com.fund.dashboard.common.TimeUtil;
import com.fund.dashboard.config.RetentionProperties;
import com.fund.dashboard.eventstore.mapper.EventLogMapper;
import com.fund.dashboard.eventstore.mapper.EventOutboxMessageMapper;
import com.fund.dashboard.statusconfig.ConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/** 事件明细保留 180 天（可配置）；分批清理过期事件与已投递 Outbox，避免长事务。 */
@Service
public class RetentionService {

    private static final Logger log = LoggerFactory.getLogger(RetentionService.class);
    private static final int MAX_ROUNDS = 1000;

    private final EventLogMapper eventLogMapper;
    private final EventOutboxMessageMapper outboxMapper;
    private final ConfigService configService;
    private final RetentionProperties retentionProperties;

    public RetentionService(EventLogMapper eventLogMapper, EventOutboxMessageMapper outboxMapper,
                            ConfigService configService, RetentionProperties retentionProperties) {
        this.eventLogMapper = eventLogMapper;
        this.outboxMapper = outboxMapper;
        this.configService = configService;
        this.retentionProperties = retentionProperties;
    }

    public CleanupResult cleanupExpired() {
        long retentionDays = configService.getLong("event_retention_days", 180);
        LocalDateTime cutoff = TimeUtil.now().minusDays(retentionDays);
        int deletedEvents = 0;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            int deleted = eventLogMapper.deleteOlderThan(cutoff, retentionProperties.getBatchSize());
            deletedEvents += deleted;
            if (deleted < retentionProperties.getBatchSize()) {
                break;
            }
        }
        int deletedOutbox = 0;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            int deleted = outboxMapper.deleteSentOlderThan(cutoff, retentionProperties.getBatchSize());
            deletedOutbox += deleted;
            if (deleted < retentionProperties.getBatchSize()) {
                break;
            }
        }
        if (deletedEvents > 0 || deletedOutbox > 0) {
            log.info("事件保留清理完成: cutoff={}, deletedEvents={}, deletedOutbox={}", cutoff, deletedEvents,
                    deletedOutbox);
        }
        return new CleanupResult(deletedEvents, deletedOutbox);
    }

    public record CleanupResult(int deletedEvents, int deletedOutbox) {
    }
}
