<script setup lang="ts">
import { computed } from 'vue';
import { EMPTY_PLACEHOLDER, formatDateTime, groupThousands } from '@/utils/format';

const props = defineProps<{
  totalHoldingAmount: string | null | undefined;
  dataUpdatedAt: string | null | undefined;
}>();

const amount = computed(() => {
  const grouped = groupThousands(props.totalHoldingAmount);
  if (grouped === EMPTY_PLACEHOLDER) return { currency: '', value: grouped };
  if (grouped.startsWith('-')) return { currency: '-¥', value: grouped.slice(1) };
  return { currency: '¥', value: grouped };
});

const updatedAtText = computed(() => formatDateTime(props.dataUpdatedAt));
</script>

<template>
  <section class="hero" aria-label="合计持仓金额">
    <div class="hero-top">
      <span class="hero-kicker">合计持仓金额</span>
      <span class="hero-ccy">CNY</span>
    </div>
    <div class="hero-amount" data-testid="total-holding-amount">
      <span v-if="amount.currency" class="cny">{{ amount.currency }}</span>{{ amount.value }}
    </div>
    <div class="hero-meta">
      <span>数据更新于 <b data-testid="data-updated-at">{{ updatedAtText }}</b></span>
    </div>
  </section>
</template>

<style scoped>
.hero {
  position: relative;
  overflow: hidden;
  padding: 26px 28px 24px;
  border-radius: 26px;
  color: var(--hero-color);
  background: var(--hero-bg);
  box-shadow: var(--hero-shadow);
}

.hero::before {
  content: "";
  position: absolute;
  right: -80px;
  top: -110px;
  width: 320px;
  height: 320px;
  border-radius: 50%;
  background: var(--hero-glow);
}

.hero::after {
  content: "";
  position: absolute;
  left: -70px;
  bottom: -120px;
  width: 260px;
  height: 260px;
  border-radius: 50%;
  border: 1px solid var(--hero-ring);
}

.hero-top {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.hero-kicker {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  letter-spacing: 0.06em;
  color: var(--hero-kicker-color);
}

.hero-kicker::before {
  content: "";
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--hero-kicker-dot);
}

.hero-ccy {
  padding: 4px 8px;
  border-radius: 999px;
  border: 1px solid var(--hero-ccy-border);
  background: var(--hero-ccy-bg);
  font-size: 11px;
  letter-spacing: 0.12em;
  color: var(--hero-ccy-color);
}

.hero-amount {
  position: relative;
  margin-top: 10px;
  font-size: clamp(34px, 8vw, 50px);
  font-weight: 700;
  line-height: 1.1;
  letter-spacing: -0.02em;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}

.hero-amount .cny {
  margin-right: 6px;
  font-size: 0.55em;
  font-weight: 600;
  vertical-align: 0.12em;
  color: var(--hero-cny-color);
}

.hero-meta {
  position: relative;
  margin-top: 14px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px 14px;
  font-size: 12.5px;
  color: var(--hero-meta-color);
}

.hero-meta b {
  font-weight: 500;
  color: var(--hero-meta-strong);
}

@media (max-width: 560px) {
  .hero {
    padding: 22px 20px;
    border-radius: 22px;
  }
}
</style>
