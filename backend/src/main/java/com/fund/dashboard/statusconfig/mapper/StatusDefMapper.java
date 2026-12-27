package com.fund.dashboard.statusconfig.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.statusconfig.entity.StatusDef;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface StatusDefMapper extends BaseMapper<StatusDef> {
    @Select("SELECT id, status_code, status_name, applicable_order_types, is_terminal, sort_order, created_at, updated_at FROM status_defs ORDER BY sort_order ASC")
    List<StatusDef> selectAllOrdered();
}
