package com.fund.dashboard.dashboard.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("user_dashboards")
public class UserDashboard {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String userId;
    private LocalDateTime dataUpdatedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
