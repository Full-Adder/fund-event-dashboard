<script setup lang="ts">
import { DEFAULT_USER_ID } from '@/constants';

withDefaults(defineProps<{ variant?: 'error' | 'forbidden' }>(), { variant: 'error' });

const emit = defineEmits<{ retry: [] }>();

const defaultDashboardHref = `/dashboard/${DEFAULT_USER_ID}`;
</script>

<template>
  <section v-if="variant === 'error'" class="feedback" role="alert" data-testid="error-state">
    <div class="feedback-icon feedback-icon--error" aria-hidden="true">
      <svg
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="2"
        stroke-linecap="round"
        stroke-linejoin="round"
      >
        <path d="M12 3.5l9 15.5H3z"></path>
        <path d="M12 10v4"></path>
        <path d="M12 17h.01"></path>
      </svg>
    </div>
    <h2 class="feedback-title">数据加载失败</h2>
    <p class="feedback-text">看板数据暂时无法获取，请稍后重试。你的持仓与订单不会受到影响。</p>
    <button type="button" class="btn btn-dark" data-testid="retry-button" @click="emit('retry')">重新加载</button>
    <p class="feedback-note">如多次重试仍失败，请稍后再试或联系服务管理员。</p>
  </section>

  <section v-else class="feedback" role="alert" data-testid="forbidden-state">
    <div class="feedback-icon feedback-icon--lock" aria-hidden="true">
      <svg
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="1.9"
        stroke-linecap="round"
        stroke-linejoin="round"
      >
        <rect x="5" y="11" width="14" height="9" rx="2"></rect>
        <path d="M8 11V8a4 4 0 0 1 8 0v3"></path>
        <path d="M12 15v2"></path>
      </svg>
    </div>
    <span class="feedback-code">403 · FORBIDDEN</span>
    <h2 class="feedback-title">暂无访问权限</h2>
    <p class="feedback-text">当前 userid 不在可访问范围内，无法查看该用户的看板。</p>
    <a class="btn btn-dark" :href="defaultDashboardHref" data-testid="back-button">返回我的看板</a>
    <p class="feedback-note">当前版本尚未接入登录态；本页面为上线前接入身份认证与数据权限后的预留状态。</p>
  </section>
</template>

<style scoped>
.feedback {
  padding: 44px 24px 38px;
  border-radius: 22px;
  text-align: center;
  background: var(--panel-bg);
  border: 1px solid var(--panel-border);
  box-shadow: var(--shadow);
}

.feedback-icon {
  width: 58px;
  height: 58px;
  display: grid;
  place-items: center;
  margin: 0 auto 16px;
  border-radius: 19px;
}

.feedback-icon svg {
  width: 26px;
  height: 26px;
}

.feedback-icon--error {
  background: var(--feedback-error-bg);
  color: var(--feedback-error-color);
}

.feedback-icon--lock {
  background: var(--feedback-lock-bg);
  color: var(--feedback-lock-color);
}

.feedback-code {
  display: inline-block;
  margin-bottom: 10px;
  padding: 4px 9px;
  border-radius: 999px;
  background: var(--feedback-code-bg);
  color: var(--feedback-code-color);
  font-family: var(--mono);
  font-size: 11px;
  letter-spacing: 0.08em;
}

.feedback-title {
  margin: 0;
  font-size: 18px;
  letter-spacing: 0.01em;
}

.feedback-text {
  max-width: 400px;
  margin: 8px auto 20px;
  font-size: 13px;
  line-height: 1.75;
  color: var(--muted);
}

.feedback-note {
  max-width: 400px;
  margin: 16px auto 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--faint);
}

@media (max-width: 560px) {
  .feedback {
    padding: 36px 18px 32px;
    border-radius: 20px;
  }
}
</style>
