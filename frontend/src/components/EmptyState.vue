<script setup lang="ts">
import { computed } from 'vue';

const props = defineProps<{ kind: 'orders' | 'holdings' }>();

const title = computed(() => (props.kind === 'orders' ? '暂无订单' : '暂无持仓'));
const subtitle = computed(() =>
  props.kind === 'orders'
    ? '最近 5 笔买入与卖出订单会显示在这里。'
    : '有持仓后，各产品的份额、净值与持仓金额会显示在这里。',
);
</script>

<template>
  <div class="empty" data-testid="empty-state">
    <span class="empty-icon" aria-hidden="true">
      <svg
        v-if="kind === 'orders'"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="1.9"
        stroke-linecap="round"
        stroke-linejoin="round"
      >
        <path d="M8 6h13"></path>
        <path d="M8 12h13"></path>
        <path d="M8 18h13"></path>
        <path d="M3 6h.01"></path>
        <path d="M3 12h.01"></path>
        <path d="M3 18h.01"></path>
      </svg>
      <svg
        v-else
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="1.8"
        stroke-linecap="round"
        stroke-linejoin="round"
      >
        <path d="M4 13l2.2-7.2A2 2 0 0 1 8.1 4.5h7.8a2 2 0 0 1 1.9 1.3L20 13"></path>
        <path d="M4 13h4.5l1 2.5h5l1-2.5H20v4.5a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z"></path>
      </svg>
    </span>
    <div class="empty-title">{{ title }}</div>
    <div class="empty-sub">{{ subtitle }}</div>
  </div>
</template>

<style scoped>
.empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 26px 12px 30px;
  text-align: center;
}

.empty-icon {
  width: 46px;
  height: 46px;
  display: grid;
  place-items: center;
  margin-bottom: 6px;
  border-radius: 15px;
  background: var(--empty-icon-bg);
  color: var(--empty-icon-color);
}

.empty-icon svg {
  width: 22px;
  height: 22px;
}

.empty-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--empty-title-color);
}

.empty-sub {
  max-width: 300px;
  font-size: 12px;
  line-height: 1.65;
  color: var(--faint);
}
</style>
