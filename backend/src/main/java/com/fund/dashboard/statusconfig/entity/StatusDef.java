package com.fund.dashboard.statusconfig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("status_defs")
public class StatusDef {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String statusCode;
    private String statusName;
    private String applicableOrderTypes;
    private Integer isTerminal;
    private Integer sortOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
