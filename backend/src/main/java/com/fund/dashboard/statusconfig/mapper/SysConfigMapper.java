package com.fund.dashboard.statusconfig.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.statusconfig.entity.SysConfig;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysConfigMapper extends BaseMapper<SysConfig> {
    @Select("SELECT id, config_key, config_value, description, created_at, updated_at FROM sys_configs WHERE config_key = #{configKey}")
    SysConfig selectByConfigKey(@Param("configKey") String configKey);
}
