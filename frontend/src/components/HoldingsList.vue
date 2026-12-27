<script setup lang="ts">
import { computed } from 'vue';
import type { Holding } from '@/types';
import { EMPTY_PLACEHOLDER, formatCurrency, formatDateTime } from '@/utils/format';
import { isHoldingMissingNav } from '@/utils/holdings';
import EmptyState from './EmptyState.vue';

const props = defineProps<{ holdings: Holding[] }>();

const hasMissingNav = computed(() => props.holdings.some(isHoldingMissingNav));
</script>

<template>
  <section class="panel" aria-labelledby="holdings-title">
    <div class="panel-head">
      <h2 id="holdings-title" class="panel-title">持仓明细</h2>
      <span class="panel-note" data-testid="holdings-count">{{ holdings.length }} 只产品</span>
    </div>
    <div v-if="holdings.length" class="holdings" data-testid="holdings-list">
      <article
        v-for="holding in holdings"
        :key="holding.productCode"
        class="holding"
        :class="{ 'holding--missing': isHoldingMissingNav(holding) }"
        data-testid="holding-card"
      >
        <div class="holding-head">
          <div class="holding-ident">
            <span class="eyebrow">产品</span>
            <span class="product-code" :title="holding.productCode" data-testid="holding-product-code">{{
              holding.productCode
            }}</span>
          </div>
          <div class="holding-value">
            <span class="eyebrow">持仓金额</span>
            <template v-if="isHoldingMissingNav(holding)">
              <span class="amount amount--none" data-testid="holding-amount">{{ EMPTY_PLACEHOLDER }}</span>
              <div><span class="nonav-flag" data-testid="nonav-flag">暂无净值</span></div>
            </template>
            <span v-else class="amount" data-testid="holding-amount">{{ formatCurrency(holding.holdingAmount) }}</span>
          </div>
        </div>
        <dl class="holding-metrics">
          <div>
            <dt>持有份额</dt>
            <dd data-testid="holding-shares">{{ holding.shares }}</dd>
          </div>
          <div>
            <dt>最新净值</dt>
            <dd data-testid="holding-nav">{{ isHoldingMissingNav(holding) ? EMPTY_PLACEHOLDER : (holding.nav ?? EMPTY_PLACEHOLDER) }}</dd>
          </div>
          <div>
            <dt>净值时间</dt>
            <dd data-testid="holding-nav-time">{{
              isHoldingMissingNav(holding) ? EMPTY_PLACEHOLDER : formatDateTime(holding.navTime)
            }}</dd>
          </div>
        </dl>
      </article>
    </div>
    <EmptyState v-else kind="holdings" />
    <p v-if="hasMissingNav" class="panel-foot" data-testid="nonav-footnote">
      合计仅统计有最新净值的产品；标注「暂无净值」的产品不参与合计，待上游净值到达后自动更新。
    </p>
  </section>
</template>

<style scoped>
.holdings {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-bottom: 6px;
}

.holding {
  min-width: 0;
  padding: 14px 16px 12px;
  border-radius: 16px;
  background: var(--holding-bg);
  border: 1px solid var(--holding-border);
}

.holding-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
}

.holding-ident {
  flex: 1;
  min-width: 0;
}

.eyebrow {
  display: block;
  margin-bottom: 4px;
  font-size: 11px;
  letter-spacing: 0.04em;
  color: var(--faint);
}

.product-code {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-family: var(--mono);
  font-size: 14px;
  font-weight: 600;
  color: var(--product-code-color);
}

.holding-value {
  flex-shrink: 0;
  text-align: right;
}

.amount {
  font-size: 18px;
  font-weight: 700;
  letter-spacing: -0.01em;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.amount--none {
  color: var(--faint);
  font-weight: 600;
}

.nonav-flag {
  display: inline-block;
  margin-top: 6px;
  padding: 3px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  color: var(--nonav-flag-color);
  background: var(--nonav-flag-bg);
}

.holding-metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px 12px;
  margin: 14px 0 0;
  padding-top: 12px;
  border-top: 1px dashed var(--metrics-border);
}

.holding-metrics dt {
  margin: 0 0 4px;
  font-size: 11px;
  color: var(--faint);
}

.holding-metrics dd {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--metric-color);
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}

.holding--missing .holding-metrics dd {
  color: var(--metric-missing-color);
}

@media (max-width: 560px) {
  .holding {
    padding: 12px 12px 10px;
  }

  .holding-metrics {
    gap: 8px;
  }

  .holding-metrics dd {
    font-size: 12.5px;
  }

  .amount {
    font-size: 16px;
  }
}
</style>
