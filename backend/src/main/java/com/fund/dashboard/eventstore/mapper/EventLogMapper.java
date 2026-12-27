package com.fund.dashboard.eventstore.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.eventstore.entity.EventLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Delete;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface EventLogMapper extends BaseMapper<EventLog> {

    String COLUMNS = "id, event_id, event_type, event_time, user_id, order_id, product_code, payload, payload_hash, received_at, created_at, updated_at";

    @Select("SELECT " + COLUMNS + " FROM event_logs WHERE event_id = #{eventId}")
    EventLog selectByEventId(@Param("eventId") String eventId);

    @Select("SELECT " + COLUMNS + " FROM event_logs WHERE event_type = 'SHARE_CHANGE' AND user_id = #{userId} AND product_code = #{productCode} ORDER BY event_time ASC, event_id ASC")
    List<EventLog> selectShareEvents(@Param("userId") String userId, @Param("productCode") String productCode);

    @Select("SELECT " + COLUMNS + " FROM event_logs WHERE event_type = 'ORDER_STATUS' AND order_id = #{orderId} ORDER BY event_time ASC, event_id ASC")
    List<EventLog> selectOrderStatusEvents(@Param("orderId") String orderId);

    @Select("SELECT " + COLUMNS + " FROM event_logs WHERE event_type = 'NAV' AND product_code = #{productCode} ORDER BY event_time DESC, event_id DESC LIMIT 1")
    EventLog selectLatestNavEvent(@Param("productCode") String productCode);

    @Select("SELECT DISTINCT order_id FROM event_logs WHERE event_type = 'ORDER_STATUS' AND order_id IS NOT NULL")
    List<String> selectDistinctOrderIds();

    @Select("SELECT DISTINCT user_id AS userId, product_code AS productCode FROM event_logs WHERE event_type = 'SHARE_CHANGE' AND user_id IS NOT NULL AND product_code IS NOT NULL")
    List<Map<String, Object>> selectDistinctShareKeys();

    @Select("SELECT DISTINCT product_code FROM event_logs WHERE event_type = 'NAV' AND product_code IS NOT NULL")
    List<String> selectDistinctNavProductCodes();

    @Delete("DELETE FROM event_logs WHERE received_at < #{cutoff} LIMIT #{limit}")
    int deleteOlderThan(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);
}
