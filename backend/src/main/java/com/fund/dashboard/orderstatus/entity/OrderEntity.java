package com.fund.dashboard.orderstatus.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("orders")
public class OrderEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderId;
    private String userId;
    private String orderType;
    private String productCode;
    private BigDecimal orderAmount;
    private String statusCode;
    private LocalDateTime statusEffectiveAt;
    private Integer isWaiting;
    private LocalDateTime waitingSince;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
