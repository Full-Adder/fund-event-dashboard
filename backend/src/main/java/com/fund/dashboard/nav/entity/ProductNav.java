package com.fund.dashboard.nav.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("product_navs")
public class ProductNav {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String productCode;
    private BigDecimal nav;
    private LocalDateTime navTime;
    private String latestEventId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
