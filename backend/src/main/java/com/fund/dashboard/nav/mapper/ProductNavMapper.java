package com.fund.dashboard.nav.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.nav.entity.ProductNav;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ProductNavMapper extends BaseMapper<ProductNav> {

    String COLUMNS = "id, product_code, nav, nav_time, latest_event_id, created_at, updated_at";

    @Insert("INSERT INTO product_navs (product_code, nav, nav_time, latest_event_id) VALUES (#{productCode}, #{nav}, #{navTime}, #{latestEventId}) ON DUPLICATE KEY UPDATE nav = VALUES(nav), nav_time = VALUES(nav_time), latest_event_id = VALUES(latest_event_id), updated_at = CURRENT_TIMESTAMP(3)")
    int upsert(@Param("productCode") String productCode, @Param("nav") BigDecimal nav,
               @Param("navTime") LocalDateTime navTime, @Param("latestEventId") String latestEventId);

    @Select("SELECT " + COLUMNS + " FROM product_navs WHERE product_code = #{productCode}")
    ProductNav selectByProductCode(@Param("productCode") String productCode);

    @Select("SELECT " + COLUMNS + " FROM product_navs WHERE product_code IN (SELECT DISTINCT product_code FROM event_logs WHERE event_type = 'NAV')")
    List<ProductNav> selectAllForAudit();
}
