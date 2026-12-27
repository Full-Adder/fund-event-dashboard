package com.fund.dashboard.orderstatus.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.orderstatus.entity.OrderEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderMapper extends BaseMapper<OrderEntity> {

    String COLUMNS = "id, order_id, user_id, order_type, product_code, order_amount, status_code, status_effective_at, is_waiting, waiting_since, created_at, updated_at";

    @Insert("INSERT INTO orders (order_id, user_id, order_type, product_code, order_amount, status_code, status_effective_at, is_waiting, waiting_since) VALUES (#{orderId}, #{userId}, #{orderType}, #{productCode}, #{orderAmount}, #{statusCode}, #{statusEffectiveAt}, #{isWaiting}, #{waitingSince}) ON DUPLICATE KEY UPDATE user_id = VALUES(user_id), order_type = VALUES(order_type), product_code = VALUES(product_code), order_amount = VALUES(order_amount), status_code = VALUES(status_code), status_effective_at = VALUES(status_effective_at), is_waiting = VALUES(is_waiting), waiting_since = VALUES(waiting_since), updated_at = CURRENT_TIMESTAMP(3)")
    int upsert(@Param("orderId") String orderId, @Param("userId") String userId, @Param("orderType") String orderType,
               @Param("productCode") String productCode, @Param("orderAmount") BigDecimal orderAmount,
               @Param("statusCode") String statusCode, @Param("statusEffectiveAt") LocalDateTime statusEffectiveAt,
               @Param("isWaiting") int isWaiting, @Param("waitingSince") LocalDateTime waitingSince);

    @Select("SELECT " + COLUMNS + " FROM orders WHERE user_id = #{userId} ORDER BY status_effective_at DESC, order_id DESC LIMIT #{limit}")
    List<OrderEntity> selectRecentByUser(@Param("userId") String userId, @Param("limit") int limit);

    @Select("SELECT " + COLUMNS + " FROM orders WHERE order_id = #{orderId}")
    OrderEntity selectByOrderId(@Param("orderId") String orderId);

    @Select("SELECT " + COLUMNS + " FROM orders WHERE order_id IN (SELECT DISTINCT order_id FROM event_logs WHERE event_type = 'ORDER_STATUS')")
    List<OrderEntity> selectAllForAudit();

    @Select("SELECT " + COLUMNS + " FROM orders WHERE is_waiting = 1 AND waiting_since < #{cutoff} ORDER BY waiting_since ASC LIMIT 100")
    List<OrderEntity> selectStaleWaiting(@Param("cutoff") LocalDateTime cutoff);
}
