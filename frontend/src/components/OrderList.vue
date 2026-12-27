<script setup lang="ts">
import type { RecentOrder } from '@/types';
import { formatCurrency, formatDateTime } from '@/utils/format';
import { getStatusTone } from '@/utils/status';
import EmptyState from './EmptyState.vue';

defineProps<{ orders: RecentOrder[] }>();

function orderTypeLabel(order: RecentOrder): string {
  return order.orderType === 'BUY' ? '买入' : '卖出';
}

function orderTypeClass(order: RecentOrder): string {
  return order.orderType === 'BUY' ? 'tag--buy' : 'tag--sell';
}
</script>

<template>
  <section class="panel" aria-labelledby="orders-title">
    <div class="panel-head">
      <h2 id="orders-title" class="panel-title">最近订单</h2>
      <span class="panel-note">最近 5 笔 · 按更新时间倒序</span>
    </div>
    <ul v-if="orders.length" class="orders" data-testid="order-list">
      <li v-for="order in orders" :key="order.orderId" class="order" data-testid="order-row">
        <div class="order-main">
          <div class="order-title">
            <span class="tag" :class="orderTypeClass(order)" data-testid="order-type">{{ orderTypeLabel(order) }}</span>
            <span class="order-id" :title="order.orderId" data-testid="order-id">{{ order.orderId }}</span>
          </div>
          <div class="order-meta">
            <span class="sr-only">产品编码</span>
            <span class="order-product" :title="`产品编码 ${order.productCode}`" data-testid="order-product">{{
              order.productCode
            }}</span>
            <span class="order-sep" aria-hidden="true"></span>
            <span class="sr-only">订单金额</span>
            <span
              class="order-amount"
              :title="`订单金额 ${formatCurrency(order.orderAmount)}`"
              data-testid="order-amount"
              >{{ formatCurrency(order.orderAmount) }}</span
            >
          </div>
        </div>
        <div class="order-side">
          <span
            class="status"
            :class="`status--${getStatusTone(order.statusCode)}`"
            :title="order.statusName"
            data-testid="order-status"
          >
            <span class="status-text">{{ order.statusName }}</span>
          </span>
          <span class="order-time" data-testid="order-time">{{ formatDateTime(order.updatedAt) }}</span>
        </div>
      </li>
    </ul>
    <EmptyState v-else kind="orders" />
  </section>
</template>

<style scoped>
.orders {
  list-style: none;
  margin: 0;
  padding: 0;
}

.order {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
  padding: 14px 0;
  border-top: 1px solid var(--line);
}

.order:first-child {
  border-top: 0;
}

.order-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.order-title {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.tag {
  flex-shrink: 0;
  padding: 4px 8px;
  border-radius: 7px;
  font-size: 11.5px;
  font-weight: 700;
  letter-spacing: 0.02em;
  line-height: 1.2;
}

.tag--buy {
  color: var(--tag-buy-color);
  background: var(--tag-buy-bg);
}

.tag--sell {
  color: var(--tag-sell-color);
  background: var(--tag-sell-bg);
}

.order-id {
  flex: 0 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-family: var(--mono);
  font-size: 13px;
  color: var(--order-id-color);
}

.order-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  padding-left: 49px;
  font-size: 12px;
  color: var(--faint);
}

.order-product {
  min-width: 0;
  flex: 0 1 auto;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-family: var(--mono);
  font-size: 12px;
  color: var(--muted);
}

.order-sep {
  width: 3px;
  height: 3px;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--faint);
}

.order-amount {
  flex-shrink: 0;
  white-space: nowrap;
  font-weight: 600;
  color: var(--order-amount-color);
  font-variant-numeric: tabular-nums;
}

.order-side {
  flex-shrink: 0;
  max-width: 46%;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 7px;
}

.order-time {
  font-size: 12px;
  color: var(--faint);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 100%;
  padding: 4px 9px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  line-height: 1.2;
  white-space: nowrap;
  overflow: hidden;
}

.status::before {
  content: "";
  flex-shrink: 0;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

/* 超长状态名在胶囊内省略，完整名称通过 title 查看 */
.status-text {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.status--info {
  color: var(--status-info-color);
  background: var(--status-info-bg);
}

.status--success {
  color: var(--status-success-color);
  background: var(--status-success-bg);
}

.status--muted {
  color: var(--status-muted-color);
  background: var(--status-muted-bg);
}

.status--danger {
  color: var(--status-danger-color);
  background: var(--status-danger-bg);
}

.status--warn {
  color: var(--status-warn-color);
  background: var(--status-warn-bg);
}

@media (max-width: 560px) {
  .order {
    gap: 10px;
  }

  .order-meta {
    padding-left: 0;
  }

  .order-side {
    max-width: 48%;
  }
}
</style>
