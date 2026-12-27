package com.fund.dashboard.position.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("holdings")
public class Holding {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String userId;
    private String productCode;
    private BigDecimal shares;
    private Integer pendingSellCount;
    private LocalDateTime oldestPendingAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
