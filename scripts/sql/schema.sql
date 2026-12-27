-- =====================================================================
-- 基金事件看板 · 数据库初始化脚本（schema.sql / Flyway V1__init.sql 同源）
-- 数据库：MySQL 8.0+（InnoDB，utf8mb4）
-- 时间口径：所有 DATETIME(3) 均按 Asia/Shanghai 存储；接口返回 ISO-8601 带 +08:00 时区。
-- 关联策略：不建物理外键，使用逻辑外键（字段 + 索引 + 应用层事务/校验）；删除/保留策略见 03.数据库设计.md。
-- =====================================================================

-- 1. 事件明细（最终事实源，保留 180 天）
CREATE TABLE IF NOT EXISTS event_logs (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  event_id VARCHAR(64) NOT NULL COMMENT '全局唯一事件ID（业务幂等键）',
  event_type VARCHAR(32) NOT NULL COMMENT '事件类型：ORDER_STATUS/SHARE_CHANGE/NAV',
  event_time DATETIME(3) NOT NULL COMMENT '业务发生时间（Asia/Shanghai）',
  user_id VARCHAR(64) NULL COMMENT '用户ID（状态/份额事件）',
  order_id VARCHAR(64) NULL COMMENT '订单ID（状态/份额事件）',
  product_code VARCHAR(64) NULL COMMENT '产品编码（份额/净值事件；状态事件亦可携带）',
  payload JSON NOT NULL COMMENT '原始事件报文',
  payload_hash CHAR(64) NOT NULL COMMENT '规范化报文 SHA-256 摘要，用于同 eventId 冲突判定',
  received_at DATETIME(3) NOT NULL COMMENT '系统接收时间（Asia/Shanghai）',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_event_logs_event_id (event_id),
  KEY idx_event_logs_user_id_product_code_event_time (user_id, product_code, event_time, event_id),
  KEY idx_event_logs_order_id_event_time (order_id, event_time, event_id),
  KEY idx_event_logs_product_code_event_time (product_code, event_time, event_id),
  KEY idx_event_logs_received_at (received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='事件明细表（事实源，保留180天）';

-- 2. 事务 Outbox（与 event_logs 同事务写入，Relay at-least-once 投递）
CREATE TABLE IF NOT EXISTS event_outbox_messages (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  event_id VARCHAR(64) NOT NULL COMMENT '事件ID（对应 event_logs.event_id）',
  event_type VARCHAR(32) NOT NULL COMMENT '事件类型',
  partition_key VARCHAR(200) NOT NULL COMMENT '分区键：orderId / userId|productCode / productCode',
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT '投递状态：PENDING/SENT',
  retry_count INT NOT NULL DEFAULT 0 COMMENT '已重试次数',
  next_attempt_at DATETIME(3) NOT NULL COMMENT '下次可尝试投递时间',
  sent_at DATETIME(3) NULL COMMENT '投递成功时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_event_outbox_messages_event_id (event_id),
  KEY idx_event_outbox_messages_status_next_attempt_at (status, next_attempt_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='事件Outbox表';

-- 3. 订单读模型（由事件回放得到；最近 5 笔订单按 status_effective_at 倒序）
CREATE TABLE IF NOT EXISTS orders (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  order_id VARCHAR(64) NOT NULL COMMENT '订单ID',
  user_id VARCHAR(64) NOT NULL COMMENT '用户ID',
  order_type VARCHAR(16) NOT NULL COMMENT '订单类型：BUY/SELL',
  product_code VARCHAR(64) NOT NULL COMMENT '产品编码',
  order_amount DECIMAL(20,2) NOT NULL COMMENT '订单金额（元）',
  status_code VARCHAR(32) NOT NULL COMMENT '当前状态码',
  status_effective_at DATETIME(3) NOT NULL COMMENT '最近一次生效状态变化的事件发生时间',
  is_waiting TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否等待缺失的前序状态事件',
  waiting_since DATETIME(3) NULL COMMENT '开始等待的未生效事件最早发生时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_orders_order_id (order_id),
  KEY idx_orders_user_id_status_effective_at (user_id, status_effective_at, order_id),
  KEY idx_orders_is_waiting_waiting_since (is_waiting, waiting_since)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单读模型表';

-- 4. 持仓读模型（份额为已入账份额；挂起卖出不体现在 shares 中）
CREATE TABLE IF NOT EXISTS holdings (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  user_id VARCHAR(64) NOT NULL COMMENT '用户ID',
  product_code VARCHAR(64) NOT NULL COMMENT '产品编码',
  shares DECIMAL(24,2) NOT NULL DEFAULT 0.00 COMMENT '已入账份额（不得为负）',
  pending_sell_count INT NOT NULL DEFAULT 0 COMMENT '挂起的卖出事件数量',
  oldest_pending_at DATETIME(3) NULL COMMENT '最早挂起卖出的事件发生时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_holdings_user_id_product_code (user_id, product_code),
  KEY idx_holdings_pending_sells (pending_sell_count, oldest_pending_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='持仓读模型表';

-- 5. 用户看板元信息（用户数据更新时间）
CREATE TABLE IF NOT EXISTS user_dashboards (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  user_id VARCHAR(64) NOT NULL COMMENT '用户ID',
  data_updated_at DATETIME(3) NULL COMMENT '最近一次成功处理该用户事件的时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_dashboards_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户看板元信息表';

-- 6. 产品最新净值读模型
CREATE TABLE IF NOT EXISTS product_navs (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  product_code VARCHAR(64) NOT NULL COMMENT '产品编码',
  nav DECIMAL(20,4) NOT NULL COMMENT '最新单位净值',
  nav_time DATETIME(3) NOT NULL COMMENT '净值时间（最新净值事件的 eventTime）',
  latest_event_id VARCHAR(64) NOT NULL COMMENT '最新净值事件ID',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_product_navs_product_code (product_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='产品最新净值读模型表';

-- 7. 状态字典（可扩展、配置化）
CREATE TABLE IF NOT EXISTS status_defs (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  status_code VARCHAR(32) NOT NULL COMMENT '状态码',
  status_name VARCHAR(64) NOT NULL COMMENT '状态中文名',
  applicable_order_types VARCHAR(32) NOT NULL DEFAULT 'BUY,SELL' COMMENT '适用订单类型（逗号分隔）',
  is_terminal TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否终态',
  sort_order INT NOT NULL DEFAULT 0 COMMENT '展示排序',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_status_defs_status_code (status_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单状态字典表';

-- 8. 状态流转规则（配置化；START 表示订单尚未进入任何状态）
CREATE TABLE IF NOT EXISTS status_transitions (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  order_type VARCHAR(16) NOT NULL COMMENT '订单类型：BUY/SELL',
  from_status VARCHAR(32) NOT NULL COMMENT '起始状态（含 START）',
  to_status VARCHAR(32) NOT NULL COMMENT '目标状态',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_status_transitions_order_type_from_status_to_status (order_type, from_status, to_status),
  KEY idx_status_transitions_order_type_from_status (order_type, from_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单状态流转规则表';

-- 9. 运行参数（阈值、保留期等）
CREATE TABLE IF NOT EXISTS sys_configs (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  config_key VARCHAR(64) NOT NULL COMMENT '配置键',
  config_value VARCHAR(512) NOT NULL COMMENT '配置值',
  description VARCHAR(255) NULL COMMENT '说明',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_sys_configs_config_key (config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统运行参数表';

-- 10. 对账差异记录
CREATE TABLE IF NOT EXISTS reconciliation_diffs (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  diff_type VARCHAR(32) NOT NULL COMMENT '差异类型：HOLDING/ORDER/NAV',
  target_key VARCHAR(200) NOT NULL COMMENT '差异对象标识',
  expected_value VARCHAR(512) NOT NULL COMMENT '期望值（按事件明细重算）',
  actual_value VARCHAR(512) NULL COMMENT '实际值（读模型）',
  detail VARCHAR(512) NULL COMMENT '差异说明',
  is_resolved TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已修复',
  resolved_at DATETIME(3) NULL COMMENT '修复时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_reconciliation_diffs_type_target_key (diff_type, target_key),
  KEY idx_reconciliation_diffs_is_resolved (is_resolved, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对账差异记录表';

-- =====================================================================
-- 初始化数据：状态字典（详见需求文档 7.1–7.3 与附录 A.5）
-- =====================================================================
INSERT INTO status_defs (status_code, status_name, applicable_order_types, is_terminal, sort_order) VALUES
  ('PURCHASE', '购买', 'BUY', 0, 1),
  ('PAYING', '支付', 'BUY', 0, 2),
  ('PAY_SUCCESS', '支付成功', 'BUY', 0, 3),
  ('BUY_CONFIRMED', '买入确认', 'BUY', 0, 4),
  ('SELLING', '卖出', 'SELL', 0, 5),
  ('SELL_CONFIRMED', '卖出确认', 'SELL', 0, 6),
  ('ARRIVED', '到账', 'SELL', 0, 7),
  ('CANCELLED', '已取消', 'BUY,SELL', 1, 8),
  ('CLOSED', '已关闭', 'BUY,SELL', 1, 9),
  ('PAY_FAILED', '支付失败', 'BUY,SELL', 0, 10),
  ('REFUNDED', '已退款', 'BUY,SELL', 1, 11)
ON DUPLICATE KEY UPDATE status_name = VALUES(status_name), applicable_order_types = VALUES(applicable_order_types), is_terminal = VALUES(is_terminal), sort_order = VALUES(sort_order);

INSERT INTO status_transitions (order_type, from_status, to_status) VALUES
  ('BUY', 'START', 'PURCHASE'),
  ('BUY', 'PURCHASE', 'PAYING'),
  ('BUY', 'PAYING', 'PAY_SUCCESS'),
  ('BUY', 'PAY_SUCCESS', 'BUY_CONFIRMED'),
  ('BUY', 'PURCHASE', 'CANCELLED'),
  ('BUY', 'PURCHASE', 'CLOSED'),
  ('BUY', 'PAYING', 'PAY_FAILED'),
  ('BUY', 'PAYING', 'CLOSED'),
  ('BUY', 'PAY_SUCCESS', 'REFUNDED'),
  ('BUY', 'BUY_CONFIRMED', 'REFUNDED'),
  ('BUY', 'PAY_FAILED', 'PAYING'),
  ('BUY', 'PAY_FAILED', 'CLOSED'),
  ('SELL', 'START', 'SELLING'),
  ('SELL', 'SELLING', 'SELL_CONFIRMED'),
  ('SELL', 'SELL_CONFIRMED', 'ARRIVED'),
  ('SELL', 'SELLING', 'CANCELLED'),
  ('SELL', 'SELLING', 'CLOSED'),
  ('SELL', 'SELL_CONFIRMED', 'PAY_FAILED'),
  ('SELL', 'PAY_FAILED', 'CLOSED'),
  ('SELL', 'ARRIVED', 'REFUNDED')
ON DUPLICATE KEY UPDATE order_type = VALUES(order_type);

INSERT INTO sys_configs (config_key, config_value, description) VALUES
  ('pending_threshold_seconds', '300', '份额卖出挂起超时告警阈值（秒）'),
  ('status_wait_threshold_seconds', '300', '订单状态等待缺失事件超时告警阈值（秒）'),
  ('event_retention_days', '180', '事件明细保留天数')
ON DUPLICATE KEY UPDATE config_value = VALUES(config_value), description = VALUES(description);
