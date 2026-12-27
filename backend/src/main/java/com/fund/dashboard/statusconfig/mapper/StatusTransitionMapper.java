package com.fund.dashboard.statusconfig.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.statusconfig.entity.StatusTransition;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface StatusTransitionMapper extends BaseMapper<StatusTransition> {
    @Select("SELECT id, order_type, from_status, to_status, created_at, updated_at FROM status_transitions")
    List<StatusTransition> selectAllTransitions();
}
