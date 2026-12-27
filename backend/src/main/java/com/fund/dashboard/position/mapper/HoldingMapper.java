package com.fund.dashboard.position.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.position.entity.Holding;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface HoldingMapper extends BaseMapper<Holding> {

    String COLUMNS = "id, user_id, product_code, shares, pending_sell_count, oldest_pending_at, created_at, updated_at";

    @Insert("INSERT INTO holdings (user_id, product_code, shares, pending_sell_count, oldest_pending_at) VALUES (#{userId}, #{productCode}, #{shares}, #{pendingSellCount}, #{oldestPendingAt}) ON DUPLICATE KEY UPDATE shares = VALUES(shares), pending_sell_count = VALUES(pending_sell_count), oldest_pending_at = VALUES(oldest_pending_at), updated_at = CURRENT_TIMESTAMP(3)")
    int upsert(@Param("userId") String userId, @Param("productCode") String productCode,
               @Param("shares") BigDecimal shares, @Param("pendingSellCount") int pendingSellCount,
               @Param("oldestPendingAt") LocalDateTime oldestPendingAt);

    @Select("SELECT " + COLUMNS + " FROM holdings WHERE user_id = #{userId} AND shares > 0 ORDER BY product_code ASC")
    List<Holding> selectPositiveByUser(@Param("userId") String userId);

    @Select("SELECT " + COLUMNS + " FROM holdings WHERE user_id = #{userId} AND product_code = #{productCode}")
    Holding selectOne(@Param("userId") String userId, @Param("productCode") String productCode);

    @Select("SELECT " + COLUMNS + " FROM holdings WHERE pending_sell_count > 0 AND oldest_pending_at < #{cutoff} ORDER BY oldest_pending_at ASC LIMIT 100")
    List<Holding> selectStalePending(@Param("cutoff") LocalDateTime cutoff);
}
