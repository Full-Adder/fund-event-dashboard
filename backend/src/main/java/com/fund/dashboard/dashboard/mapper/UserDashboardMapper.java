package com.fund.dashboard.dashboard.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.dashboard.entity.UserDashboard;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

@Mapper
public interface UserDashboardMapper extends BaseMapper<UserDashboard> {

    @Insert("INSERT INTO user_dashboards (user_id, data_updated_at) VALUES (#{userId}, #{dataUpdatedAt}) ON DUPLICATE KEY UPDATE data_updated_at = VALUES(data_updated_at), updated_at = CURRENT_TIMESTAMP(3)")
    int upsertDataUpdatedAt(@Param("userId") String userId, @Param("dataUpdatedAt") LocalDateTime dataUpdatedAt);

    @Select("SELECT id, user_id, data_updated_at, created_at, updated_at FROM user_dashboards WHERE user_id = #{userId}")
    UserDashboard selectByUserId(@Param("userId") String userId);
}
