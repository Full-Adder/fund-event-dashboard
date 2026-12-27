<script setup lang="ts">
import BrandBar from '@/components/BrandBar.vue';
import FeedbackState from '@/components/FeedbackState.vue';
import HeroCard from '@/components/HeroCard.vue';
import HoldingsList from '@/components/HoldingsList.vue';
import OrderList from '@/components/OrderList.vue';
import Skeleton from '@/components/Skeleton.vue';
import { useDashboard } from '@/composables/useDashboard';

const props = defineProps<{ userId: string }>();

const { status, data, reload } = useDashboard(() => props.userId);

function refresh(): void {
  void reload();
}
</script>

<template>
  <main class="dashboard-shell">
    <div class="app" :aria-busy="status === 'loading' ? 'true' : undefined" aria-live="polite">
      <template v-if="status === 'loading'">
        <BrandBar loading />
        <Skeleton />
      </template>

      <template v-else-if="status === 'success' && data">
        <BrandBar :user-id="data.userId" show-refresh @refresh="refresh" />
        <HeroCard :total-holding-amount="data.totalHoldingAmount" :data-updated-at="data.dataUpdatedAt" />
        <OrderList :orders="data.recentOrders" />
        <HoldingsList :holdings="data.holdings" />
      </template>

      <template v-else-if="status === 'forbidden'">
        <BrandBar :user-id="userId" />
        <FeedbackState variant="forbidden" />
      </template>

      <template v-else>
        <BrandBar :user-id="userId" />
        <FeedbackState variant="error" @retry="refresh" />
      </template>
    </div>
  </main>
</template>

<style scoped>
.dashboard-shell {
  max-width: 920px;
  margin: 0 auto;
  padding: 32px 20px 56px;
}

.app {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

@media (max-width: 560px) {
  .dashboard-shell {
    padding: 22px 14px 44px;
  }
}
</style>
