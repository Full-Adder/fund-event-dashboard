package com.fund.dashboard.reconcile.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("reconciliation_diffs")
public class ReconciliationDiff {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String diffType;
    private String targetKey;
    private String expectedValue;
    private String actualValue;
    private String detail;
    private Integer isResolved;
    private LocalDateTime resolvedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
