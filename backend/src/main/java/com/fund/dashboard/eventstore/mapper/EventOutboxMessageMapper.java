package com.fund.dashboard.eventstore.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.eventstore.entity.EventOutboxMessage;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface EventOutboxMessageMapper extends BaseMapper<EventOutboxMessage> {

    String COLUMNS = "id, event_id, event_type, partition_key, status, retry_count, next_attempt_at, sent_at, created_at, updated_at";

    @Select("SELECT " + COLUMNS + " FROM event_outbox_messages WHERE status = 'PENDING' AND next_attempt_at <= #{now} ORDER BY id ASC LIMIT #{limit}")
    List<EventOutboxMessage> selectPending(@Param("now") LocalDateTime now, @Param("limit") int limit);

    @Update("UPDATE event_outbox_messages SET status = 'SENT', sent_at = #{sentAt}, updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id} AND status = 'PENDING'")
    int markSent(@Param("id") Long id, @Param("sentAt") LocalDateTime sentAt);

    @Update("UPDATE event_outbox_messages SET retry_count = #{retryCount}, next_attempt_at = #{nextAttemptAt}, updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id}")
    int markRetry(@Param("id") Long id, @Param("retryCount") int retryCount, @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

    @Delete("DELETE FROM event_outbox_messages WHERE status = 'SENT' AND created_at < #{cutoff} LIMIT #{limit}")
    int deleteSentOlderThan(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);
}
