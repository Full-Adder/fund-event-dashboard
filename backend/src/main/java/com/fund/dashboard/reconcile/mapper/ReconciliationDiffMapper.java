package com.fund.dashboard.reconcile.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fund.dashboard.reconcile.entity.ReconciliationDiff;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface ReconciliationDiffMapper extends BaseMapper<ReconciliationDiff> {
    @Update("UPDATE reconciliation_diffs SET is_resolved = 1, resolved_at = #{resolvedAt}, updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id}")
    int markResolved(@Param("id") Long id, @Param("resolvedAt") LocalDateTime resolvedAt);
}
