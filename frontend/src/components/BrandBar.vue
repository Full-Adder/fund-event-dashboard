<script setup lang="ts">
import ThemeToggleButton from './ThemeToggleButton.vue';

withDefaults(
  defineProps<{
    userId?: string;
    /** 加载中：userid 位置显示骨架 chip，隐藏刷新按钮，主题切换保持可用 */
    loading?: boolean;
    showRefresh?: boolean;
  }>(),
  { userId: '', loading: false, showRefresh: false },
);

const emit = defineEmits<{ refresh: [] }>();
</script>

<template>
  <header class="appbar">
    <div class="brand">
      <span class="brand-mark" aria-hidden="true">
        <svg
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="2.2"
          stroke-linecap="round"
          stroke-linejoin="round"
        >
          <path d="M4 17l5-5 4 3 7-8"></path>
          <path d="M15 7h5v5"></path>
        </svg>
      </span>
      <div class="brand-copy">
        <div class="brand-name">基金看板</div>
        <div class="brand-sub">持仓与订单状态</div>
      </div>
    </div>
    <div class="appbar-right">
      <span v-if="loading" class="skeleton sk-chip" aria-hidden="true"></span>
      <span v-else class="user-chip" :title="userId" data-testid="user-chip">{{ userId }}</span>
      <ThemeToggleButton />
      <button
        v-if="showRefresh && !loading"
        type="button"
        class="icon-btn"
        aria-label="刷新看板"
        title="刷新看板"
        data-testid="refresh-button"
        @click="emit('refresh')"
      >
        <svg
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <path d="M20 11a8 8 0 1 0-2.3 6.3"></path>
          <path d="M20 4v7h-7"></path>
        </svg>
      </button>
    </div>
  </header>
</template>

<style scoped>
.appbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 18px;
  border-radius: 20px;
  background: var(--appbar-bg);
  border: 1px solid var(--appbar-border);
  box-shadow: var(--shadow);
}

.brand {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.brand-mark {
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  display: grid;
  place-items: center;
  border-radius: 13px;
  background: var(--brand-mark-bg);
  color: var(--brand-mark-color);
  box-shadow: var(--brand-mark-shadow);
}

.brand-mark svg {
  width: 22px;
  height: 22px;
}

.brand-copy {
  min-width: 0;
}

.brand-name {
  font-size: 17px;
  font-weight: 700;
  letter-spacing: 0.01em;
  white-space: nowrap;
}

.brand-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--faint);
  white-space: nowrap;
}

.appbar-right {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.user-chip {
  max-width: 170px;
  padding: 6px 10px;
  border: 1px solid var(--chip-border);
  border-radius: 999px;
  background: var(--chip-bg);
  color: var(--chip-color);
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

@media (max-width: 560px) {
  .appbar {
    padding: 12px 14px;
    border-radius: 18px;
  }

  .user-chip {
    max-width: 110px;
  }
}
</style>
