package com.fund.dashboard.statusconfig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("status_transitions")
public class StatusTransition {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderType;
    private String fromStatus;
    private String toStatus;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
