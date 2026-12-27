<script setup lang="ts">
import { computed, reactive, ref } from 'vue';
import ThemeToggleButton from '@/components/ThemeToggleButton.vue';
import { EVENT_PATHS, sendNavEvent, sendOrderStatusEvent, sendShareChangeEvent } from '@/api/events';
import { normalizeApiError } from '@/api/http';
import { DEFAULT_USER_ID } from '@/constants';
import type { ApiEnvelope, EventReceipt, EventType, NavEvent, OrderStatusEvent, ShareChangeEvent } from '@/types';
import { formatClockTime } from '@/utils/format';
import {
  EVENT_TYPE_LABELS,
  KNOWN_STATUS_CODES,
  SCENARIO_DESCRIPTIONS,
  buildScenario,
  formatEventTime,
  generateEventId,
  parseJsonObject,
  sleep,
  validateEventPayload,
  type ScenarioKey,
} from '@/utils/events';

type InputMode = 'form' | 'json';

interface EventLogEntry {
  id: number;
  label: string;
  eventType: EventType;
  path: string;
  sentAt: string;
  payload: Record<string, unknown>;
  ok: boolean;
  httpStatus?: number;
  errorCode?: string;
  /** 展示用的成功回执或错误响应体 */
  response: unknown;
  duplicate: boolean;
}

const EVENT_TYPES: EventType[] = ['order-status', 'share-change', 'nav'];
const SCENARIO_BUTTONS: { key: ScenarioKey; label: string }[] = [
  { key: 'normal-buy', label: '正常买入流程' },
  { key: 'out-of-order', label: '乱序（先发 SELL 后发 BUY）' },
  { key: 'missing-middle-status', label: '状态缺中间态' },
  { key: 'stale-nav', label: '旧净值晚到' },
];

// 全局参数：事件表单与场景按钮共用
const userId = ref(DEFAULT_USER_ID);
const productCode = ref('F000001');

const eventType = ref<EventType>('order-status');
const mode = ref<InputMode>('form');
const eventId = ref('');
const eventTime = ref('');
const orderStatusForm = reactive({
  orderId: 'ord-buy-0001',
  orderType: 'BUY' as 'BUY' | 'SELL',
  orderAmount: '25000.00',
  toStatus: 'PAY_SUCCESS',
});
const shareChangeForm = reactive({
  orderId: 'ord-buy-0001',
  direction: 'BUY' as 'BUY' | 'SELL',
  shares: '100.00',
});
const navForm = reactive({ nav: '1.2345' });
const jsonText = ref('');
const formError = ref('');

const busy = ref(false);
const progress = ref('');
const logs = ref<EventLogEntry[]>([]);
const lastSent = ref<{ eventType: EventType; payload: Record<string, unknown> } | null>(null);
const scenarioHint = ref<string>(SCENARIO_DESCRIPTIONS['normal-buy']);
let logSequence = 0;

const dashboardHref = computed(() => `/dashboard/${encodeURIComponent(userId.value.trim() || DEFAULT_USER_ID)}`);

function eventIdPrefix(type: EventType): string {
  if (type === 'order-status') return 'evt-st';
  if (type === 'share-change') return 'evt-sh';
  return 'evt-nav';
}

function regenerateEventId(): void {
  eventId.value = generateEventId(eventIdPrefix(eventType.value));
}

function setEventTimeNow(): void {
  eventTime.value = formatEventTime();
}

function regenerateMeta(): void {
  regenerateEventId();
  setEventTimeNow();
}

function buildFormPayload(): Record<string, unknown> {
  const base = { eventId: eventId.value.trim(), eventTime: eventTime.value.trim() };
  if (eventType.value === 'order-status') {
    return {
      ...base,
      userId: userId.value.trim(),
      orderId: orderStatusForm.orderId.trim(),
      orderType: orderStatusForm.orderType,
      productCode: productCode.value.trim(),
      orderAmount: orderStatusForm.orderAmount.trim(),
      toStatus: orderStatusForm.toStatus.trim(),
    };
  }
  if (eventType.value === 'share-change') {
    return {
      ...base,
      userId: userId.value.trim(),
      orderId: shareChangeForm.orderId.trim(),
      productCode: productCode.value.trim(),
      direction: shareChangeForm.direction,
      shares: shareChangeForm.shares.trim(),
    };
  }
  return {
    ...base,
    productCode: productCode.value.trim(),
    nav: navForm.nav.trim(),
  };
}

function applyPayloadToForm(raw: Record<string, unknown>): void {
  if (typeof raw.userId === 'string') userId.value = raw.userId;
  if (typeof raw.productCode === 'string') productCode.value = raw.productCode;
  if (typeof raw.eventId === 'string') eventId.value = raw.eventId;
  if (typeof raw.eventTime === 'string') eventTime.value = raw.eventTime;

  if (eventType.value === 'order-status') {
    if (typeof raw.orderId === 'string') orderStatusForm.orderId = raw.orderId;
    if (raw.orderType === 'BUY' || raw.orderType === 'SELL') orderStatusForm.orderType = raw.orderType;
    if (typeof raw.orderAmount === 'string') orderStatusForm.orderAmount = raw.orderAmount;
    if (typeof raw.toStatus === 'string') orderStatusForm.toStatus = raw.toStatus;
  } else if (eventType.value === 'share-change') {
    if (typeof raw.orderId === 'string') shareChangeForm.orderId = raw.orderId;
    if (raw.direction === 'BUY' || raw.direction === 'SELL') shareChangeForm.direction = raw.direction;
    if (typeof raw.shares === 'string') shareChangeForm.shares = raw.shares;
  } else if (typeof raw.nav === 'string') {
    navForm.nav = raw.nav;
  }
}

function selectMode(next: InputMode): void {
  if (next === mode.value) return;
  if (next === 'json') {
    jsonText.value = JSON.stringify(buildFormPayload(), null, 2);
    mode.value = 'json';
    formError.value = '';
    return;
  }
  const parsed = parseJsonObject(jsonText.value);
  mode.value = 'form';
  if (!parsed.ok) {
    // 非法 JSON 无法回填：切回表单并保留上次表单内容，避免用户被困在 JSON 模式
    formError.value = `当前 JSON 无法解析，已保留上次表单内容：${parsed.error}`;
    return;
  }
  applyPayloadToForm(parsed.value);
  formError.value = '';
}

function selectEventType(next: EventType): void {
  if (next === eventType.value) return;
  eventType.value = next;
  formError.value = '';
  regenerateMeta();
  if (mode.value === 'json') {
    jsonText.value = JSON.stringify(buildFormPayload(), null, 2);
  }
}

function clonePayload(payload: Record<string, unknown>): Record<string, unknown> {
  return JSON.parse(JSON.stringify(payload)) as Record<string, unknown>;
}

function appendLog(draft: Omit<EventLogEntry, 'id'>): void {
  logSequence += 1;
  logs.value = [{ id: logSequence, ...draft }, ...logs.value].slice(0, 60);
}

async function dispatchEvent(type: EventType, rawPayload: unknown, label: string): Promise<boolean> {
  const validation = validateEventPayload(type, rawPayload);
  if (!validation.valid) {
    formError.value = validation.errors.join('；');
    return false;
  }
  const payload = clonePayload(rawPayload as Record<string, unknown>);
  // 先记录再发送：网络失败后「重发上一事件」仍复用同一 eventId 与原报文
  lastSent.value = { eventType: type, payload: clonePayload(payload) };
  const sentAt = formatClockTime(new Date());

  try {
    let response: ApiEnvelope<EventReceipt>;
    if (type === 'order-status') {
      response = await sendOrderStatusEvent(payload as unknown as OrderStatusEvent);
    } else if (type === 'share-change') {
      response = await sendShareChangeEvent(payload as unknown as ShareChangeEvent);
    } else {
      response = await sendNavEvent(payload as unknown as NavEvent);
    }
    appendLog({
      label,
      eventType: type,
      path: EVENT_PATHS[type],
      sentAt,
      payload,
      ok: true,
      httpStatus: 200,
      response,
      duplicate: response.data?.duplicate === true,
    });
    return true;
  } catch (cause) {
    const apiError = normalizeApiError(cause);
    appendLog({
      label,
      eventType: type,
      path: EVENT_PATHS[type],
      sentAt,
      payload,
      ok: false,
      httpStatus: apiError.status,
      errorCode: apiError.code,
      response: apiError.body ?? { code: apiError.code, message: apiError.message, data: null },
      duplicate: false,
    });
    return false;
  }
}

async function submitCurrent(): Promise<void> {
  if (busy.value) return;
  formError.value = '';

  let payload: unknown;
  if (mode.value === 'json') {
    const parsed = parseJsonObject(jsonText.value);
    if (!parsed.ok) {
      formError.value = parsed.error;
      return;
    }
    payload = parsed.value;
  } else {
    payload = buildFormPayload();
  }

  const validation = validateEventPayload(eventType.value, payload);
  if (!validation.valid) {
    formError.value = validation.errors.join('；');
    return;
  }

  busy.value = true;
  try {
    await dispatchEvent(eventType.value, payload, `手动发送 · ${EVENT_TYPE_LABELS[eventType.value]}`);
  } finally {
    busy.value = false;
  }
}

async function resendLast(): Promise<void> {
  if (busy.value) return;
  formError.value = '';
  const last = lastSent.value;
  if (!last) {
    formError.value = '暂无可重发的事件，请先发送一条事件或运行一个场景。';
    return;
  }
  busy.value = true;
  try {
    await dispatchEvent(last.eventType, last.payload, `重发上一事件 · ${EVENT_TYPE_LABELS[last.eventType]}`);
  } finally {
    busy.value = false;
  }
}

function showScenarioHint(key: ScenarioKey): void {
  scenarioHint.value = SCENARIO_DESCRIPTIONS[key];
}

async function runScenario(key: ScenarioKey): Promise<void> {
  if (busy.value) return;
  formError.value = '';

  // 每次点击都重新构造：新的 eventId / orderId / eventTime
  const plan = buildScenario(key, { userId: userId.value.trim(), productCode: productCode.value.trim() });
  for (const step of plan.steps) {
    const validation = validateEventPayload(step.eventType, step.payload);
    if (!validation.valid) {
      formError.value = `场景参数不合法：${validation.errors.join('；')}`;
      return;
    }
  }

  busy.value = true;
  runningHint(key);
  try {
    for (let index = 0; index < plan.steps.length; index += 1) {
      const step = plan.steps[index];
      progress.value = `${plan.title}（${index + 1}/${plan.steps.length}）：${step.label}`;
      if (step.delayBeforeMs) {
        await sleep(step.delayBeforeMs);
      }
      await dispatchEvent(step.eventType, step.payload, `${plan.title} · ${step.label}`);
    }
  } finally {
    busy.value = false;
    progress.value = '';
  }
}

function runningHint(key: ScenarioKey): void {
  scenarioHint.value = SCENARIO_DESCRIPTIONS[key];
}

function clearLogs(): void {
  logs.value = [];
}

function badgeText(entry: EventLogEntry): string {
  if (entry.ok) return entry.duplicate ? '成功 · duplicate=true' : '成功';
  const parts = ['失败'];
  if (entry.httpStatus !== undefined) parts.push(`HTTP ${entry.httpStatus}`);
  if (entry.errorCode && entry.errorCode !== `HTTP_${entry.httpStatus}`) parts.push(entry.errorCode);
  return parts.join(' · ');
}

function prettyJson(value: unknown): string {
  try {
    return JSON.stringify(value, null, 2) ?? String(value);
  } catch {
    return String(value);
  }
}

// 首屏即生成唯一 eventId 与当前 eventTime（+08:00）
regenerateMeta();
</script>

<template>
  <main class="sim-shell">
    <header class="sim-header">
      <div class="sim-header-copy">
        <span class="badge">TEST TOOL · 仅开发 / 测试环境</span>
        <h1>上游事件模拟器</h1>
        <p>
          构造并发送三类上游事件，验证正常流程、幂等重发、乱序、状态缺中间态与旧净值晚到。该页面只在测试构建中注册，不会进入生产构建。
        </p>
      </div>
      <ThemeToggleButton />
    </header>

    <section class="console" aria-labelledby="sim-global-title">
      <div class="console-top">
        <div id="sim-global-title" class="console-title">
          <span class="console-dot"></span><span>全局参数与看板入口</span>
        </div>
        <span class="console-tip">事件表单与场景按钮共用这里的 userId / productCode</span>
      </div>
      <div class="sim-grid">
        <div class="field">
          <label class="field-label" for="simUserId">userid</label>
          <input
            id="simUserId"
            v-model="userId"
            class="input input--mono"
            type="text"
            spellcheck="false"
            autocomplete="off"
            data-testid="user-id-input"
          />
        </div>
        <div class="field">
          <label class="field-label" for="simProductCode">产品编码 productCode</label>
          <input
            id="simProductCode"
            v-model="productCode"
            class="input input--mono"
            type="text"
            spellcheck="false"
            autocomplete="off"
            data-testid="product-code-input"
          />
        </div>
        <div class="field">
          <span class="field-label">查看看板</span>
          <a
            class="btn btn-dark sim-open-link"
            :href="dashboardHref"
            :title="dashboardHref"
            data-testid="open-dashboard-link"
            >打开看板 →</a
          >
        </div>
      </div>
      <p class="query-hint">
        当前看板地址：<code data-testid="dashboard-path">{{ dashboardHref }}</code>。事件处理存在短暂可见性延迟（约 2 秒），运行场景后可打开看板查看结果；如未更新，可稍后点击看板右上角刷新。
      </p>
    </section>

    <section class="console" aria-labelledby="sim-scenario-title">
      <div class="console-top">
        <div id="sim-scenario-title" class="console-title">
          <span class="console-dot"></span><span>场景</span>
        </div>
        <span class="console-tip">自动生成唯一 eventId 与当前 eventTime（含 +08:00）</span>
      </div>
      <div class="state-pills" role="group" aria-label="模拟场景">
        <button
          v-for="button in SCENARIO_BUTTONS"
          :key="button.key"
          type="button"
          class="pill"
          :disabled="busy"
          :title="SCENARIO_DESCRIPTIONS[button.key]"
          :data-testid="`scenario-${button.key}`"
          @mouseenter="showScenarioHint(button.key)"
          @focus="showScenarioHint(button.key)"
          @click="runScenario(button.key)"
        >
          {{ button.label }}
        </button>
        <button
          type="button"
          class="pill"
          :disabled="busy"
          title="以完全相同的 eventId 与报文重发上一事件，验证回执 duplicate=true"
          data-testid="resend-button"
          @click="resendLast"
        >
          重发上一事件
        </button>
      </div>
      <p class="query-hint" data-testid="scenario-hint">{{ scenarioHint }}</p>
      <p v-if="progress" class="sim-progress" role="status" data-testid="scenario-progress">{{ progress }}</p>
    </section>

    <section class="console" aria-labelledby="sim-event-title">
      <div class="console-top">
        <div id="sim-event-title" class="console-title">
          <span class="console-dot"></span><span>构造事件</span>
        </div>
        <div class="state-pills" role="group" aria-label="输入方式">
          <button
            type="button"
            class="pill"
            :aria-pressed="mode === 'form'"
            :disabled="busy"
            data-testid="mode-form"
            @click="selectMode('form')"
          >
            表单
          </button>
          <button
            type="button"
            class="pill"
            :aria-pressed="mode === 'json'"
            :disabled="busy"
            data-testid="mode-json"
            @click="selectMode('json')"
          >
            JSON
          </button>
        </div>
      </div>

      <div class="event-tabs" role="tablist" aria-label="事件类型">
        <button
          v-for="type in EVENT_TYPES"
          :key="type"
          type="button"
          role="tab"
          class="pill"
          :aria-selected="eventType === type"
          :disabled="busy"
          :data-testid="`event-tab-${type}`"
          @click="selectEventType(type)"
        >
          {{ EVENT_TYPE_LABELS[type] }}
        </button>
      </div>

      <div v-if="mode === 'form'" class="sim-form">
        <div class="sim-grid">
          <div class="field">
            <label class="field-label" for="simEventId">eventId</label>
            <div class="input-row">
              <input
                id="simEventId"
                v-model="eventId"
                class="input input--mono"
                type="text"
                spellcheck="false"
                autocomplete="off"
                data-testid="event-id-input"
              />
              <button
                type="button"
                class="btn btn-ghost btn-small"
                title="重新生成唯一 eventId"
                data-testid="regenerate-event-id-button"
                @click="regenerateEventId"
              >
                重新生成
              </button>
            </div>
          </div>
          <div class="field">
            <label class="field-label" for="simEventTime">eventTime（ISO-8601 带时区）</label>
            <div class="input-row">
              <input
                id="simEventTime"
                v-model="eventTime"
                class="input input--mono"
                type="text"
                spellcheck="false"
                autocomplete="off"
                data-testid="event-time-input"
              />
              <button
                type="button"
                class="btn btn-ghost btn-small"
                title="填入当前时间（+08:00）"
                data-testid="now-event-time-button"
                @click="setEventTimeNow"
              >
                现在
              </button>
            </div>
          </div>
        </div>

        <div v-if="eventType === 'order-status'" class="sim-grid sim-grid--spaced">
          <div class="field">
            <label class="field-label" for="simOrderId">orderId</label>
            <input id="simOrderId" v-model="orderStatusForm.orderId" class="input input--mono" type="text" spellcheck="false" autocomplete="off" data-testid="order-id-input" />
          </div>
          <div class="field">
            <label class="field-label" for="simOrderType">orderType</label>
            <select id="simOrderType" v-model="orderStatusForm.orderType" class="input" data-testid="order-type-select">
              <option value="BUY">BUY（买入）</option>
              <option value="SELL">SELL（卖出）</option>
            </select>
          </div>
          <div class="field">
            <label class="field-label" for="simOrderAmount">orderAmount</label>
            <input id="simOrderAmount" v-model="orderStatusForm.orderAmount" class="input input--mono" type="text" inputmode="decimal" spellcheck="false" autocomplete="off" data-testid="order-amount-input" />
          </div>
          <div class="field">
            <label class="field-label" for="simToStatus">toStatus（可输入未登记的新状态码）</label>
            <input id="simToStatus" v-model="orderStatusForm.toStatus" class="input input--mono" type="text" list="status-code-options" spellcheck="false" autocomplete="off" data-testid="to-status-input" />
          </div>
        </div>

        <div v-else-if="eventType === 'share-change'" class="sim-grid sim-grid--spaced">
          <div class="field">
            <label class="field-label" for="simShareOrderId">orderId</label>
            <input id="simShareOrderId" v-model="shareChangeForm.orderId" class="input input--mono" type="text" spellcheck="false" autocomplete="off" data-testid="order-id-input" />
          </div>
          <div class="field">
            <label class="field-label" for="simDirection">direction</label>
            <select id="simDirection" v-model="shareChangeForm.direction" class="input" data-testid="direction-select">
              <option value="BUY">BUY（购入，正增量）</option>
              <option value="SELL">SELL（卖出，负增量）</option>
            </select>
          </div>
          <div class="field">
            <label class="field-label" for="simShares">shares（大于 0，最多 2 位小数）</label>
            <input id="simShares" v-model="shareChangeForm.shares" class="input input--mono" type="text" inputmode="decimal" spellcheck="false" autocomplete="off" data-testid="shares-input" />
          </div>
        </div>

        <div v-else class="sim-grid sim-grid--spaced">
          <div class="field">
            <label class="field-label" for="simNav">nav（4 位小数）</label>
            <input id="simNav" v-model="navForm.nav" class="input input--mono" type="text" inputmode="decimal" spellcheck="false" autocomplete="off" data-testid="nav-input" />
          </div>
        </div>

        <p class="form-hint">
          userId、productCode 取自上方「全局参数与看板入口」；eventId、eventTime 自动生成后可手动修改。同一 eventId 重复发送相同报文可验证幂等（duplicate=true）。
        </p>
      </div>

      <div v-else class="sim-json">
        <label class="field-label" for="simJsonText">请求体 JSON（{{ EVENT_TYPE_LABELS[eventType] }}）</label>
        <textarea
          id="simJsonText"
          v-model="jsonText"
          class="input input--mono textarea"
          spellcheck="false"
          autocomplete="off"
          data-testid="json-textarea"
        ></textarea>
        <p class="form-hint">JSON 模式按原始字段发送；切回表单会解析当前 JSON 并回填对应字段。</p>
      </div>

      <datalist id="status-code-options">
        <option v-for="status in KNOWN_STATUS_CODES" :key="status.code" :value="status.code">{{ status.name }}</option>
      </datalist>

      <div class="form-actions">
        <button type="button" class="btn btn-dark" :disabled="busy" data-testid="send-event-button" @click="submitCurrent">
          {{ busy ? '发送中…' : '发送事件' }}
        </button>
        <button type="button" class="btn btn-ghost" :disabled="busy" data-testid="regenerate-meta-button" @click="regenerateMeta">
          重新生成 eventId / eventTime
        </button>
      </div>
      <p v-if="formError" class="form-error" role="alert" data-testid="form-error">{{ formError }}</p>
    </section>

    <section class="panel" aria-labelledby="sim-logs-title">
      <div class="panel-head">
        <h2 id="sim-logs-title" class="panel-title">请求记录</h2>
        <div class="log-head-actions">
          <span class="panel-note" data-testid="log-count">{{ logs.length }} 条</span>
          <button type="button" class="btn btn-ghost btn-small" :disabled="!logs.length || busy" data-testid="clear-logs-button" @click="clearLogs">
            清空
          </button>
        </div>
      </div>
      <p v-if="!logs.length" class="log-empty" data-testid="logs-empty">
        还没有请求记录。发送一条事件或点击上方场景按钮，每次请求的报文与响应会显示在这里。
      </p>
      <ul v-else class="log-list" data-testid="log-list">
        <li v-for="entry in logs" :key="entry.id" class="log-item" data-testid="log-item">
          <div class="log-head">
            <span class="log-index">#{{ entry.id }}</span>
            <span class="log-label">{{ entry.label }}</span>
            <span
              class="log-badge"
              :class="entry.ok ? (entry.duplicate ? 'log-badge--dup' : 'log-badge--ok') : 'log-badge--error'"
              data-testid="log-badge"
              >{{ badgeText(entry) }}</span
            >
            <span class="log-time">{{ entry.sentAt }}</span>
          </div>
          <div class="log-endpoint">
            <span class="log-method">POST</span>
            <span class="log-url">{{ entry.path }}</span>
          </div>
          <div class="log-block">
            <div class="log-block-title">请求体</div>
            <pre class="log-pre" data-testid="log-payload">{{ prettyJson(entry.payload) }}</pre>
          </div>
          <div class="log-block">
            <div class="log-block-title">{{ entry.ok ? '响应' : '错误响应' }}</div>
            <pre class="log-pre" data-testid="log-response">{{ prettyJson(entry.response) }}</pre>
          </div>
        </li>
      </ul>
    </section>
  </main>
</template>

<style scoped>
.sim-shell {
  max-width: 960px;
  margin: 0 auto;
  padding: 32px 20px 56px;
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.sim-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 0 4px;
}

.sim-header-copy {
  min-width: 0;
}

.sim-header h1 {
  margin: 12px 0 6px;
  font-size: 22px;
  line-height: 1.3;
  letter-spacing: -0.01em;
}

.sim-header p {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--muted);
}

.sim-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px 14px;
}

.sim-grid--spaced {
  margin-top: 12px;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.field-label {
  font-size: 12px;
  line-height: 1.45;
  color: var(--muted);
}

.input {
  width: 100%;
  min-width: 0;
  padding: 9px 11px;
  border: 1px solid var(--field-border);
  border-radius: 11px;
  background: var(--field-bg);
  color: var(--field-color);
  font-size: 13px;
  line-height: 1.4;
  outline: none;
  transition: border-color 0.16s ease, box-shadow 0.16s ease;
}

.input::placeholder {
  color: var(--field-placeholder);
}

.input:focus {
  border-color: var(--focus-ring);
  box-shadow: 0 0 0 3px var(--field-focus-ring);
}

.input--mono {
  font-family: var(--mono);
  font-size: 12.5px;
}

.input option {
  background: var(--field-bg);
  color: var(--field-color);
}

.textarea {
  min-height: 208px;
  margin-top: 6px;
  line-height: 1.65;
  resize: vertical;
}

.input-row {
  display: flex;
  gap: 6px;
  min-width: 0;
}

.input-row .input {
  flex: 1;
}

.input-row .btn {
  flex-shrink: 0;
  padding-left: 10px;
  padding-right: 10px;
}

.event-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
}

.sim-open-link {
  align-self: flex-start;
}

.form-hint {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--faint);
}

.form-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-top: 16px;
}

.sim-progress {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--muted);
  overflow-wrap: anywhere;
}

.form-error {
  margin: 10px 0 0;
  padding: 9px 12px;
  border-radius: 11px;
  background: var(--status-danger-bg);
  color: var(--status-danger-color);
  font-size: 12.5px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.log-head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.log-empty {
  margin: 10px 0 12px;
  padding: 22px 12px;
  text-align: center;
  font-size: 12.5px;
  line-height: 1.7;
  color: var(--faint);
}

.log-list {
  list-style: none;
  margin: 8px 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.log-item {
  min-width: 0;
  padding: 12px 14px;
  border-radius: 14px;
  background: var(--holding-bg);
  border: 1px solid var(--holding-border);
}

.log-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  min-width: 0;
  margin-bottom: 8px;
}

.log-index {
  font-family: var(--mono);
  font-size: 11px;
  color: var(--faint);
}

.log-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ink);
  overflow-wrap: anywhere;
}

.log-badge {
  padding: 3px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
  line-height: 1.3;
  white-space: nowrap;
}

.log-badge--ok {
  color: var(--status-success-color);
  background: var(--status-success-bg);
}

.log-badge--dup {
  color: var(--status-warn-color);
  background: var(--status-warn-bg);
}

.log-badge--error {
  color: var(--status-danger-color);
  background: var(--status-danger-bg);
}

.log-time {
  margin-left: auto;
  font-size: 11.5px;
  color: var(--faint);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.log-endpoint {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
  min-width: 0;
  margin-bottom: 8px;
}

.log-method {
  padding: 2px 6px;
  border-radius: 6px;
  background: var(--code-bg);
  color: var(--code-color);
  font-family: var(--mono);
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.06em;
}

.log-url {
  font-family: var(--mono);
  font-size: 11.5px;
  color: var(--muted);
  overflow-wrap: anywhere;
}

.log-block {
  margin-top: 8px;
  min-width: 0;
}

.log-block-title {
  margin-bottom: 4px;
  font-size: 11px;
  letter-spacing: 0.04em;
  color: var(--faint);
}

.log-pre {
  margin: 0;
  padding: 10px 12px;
  border-radius: 11px;
  background: var(--log-pre-bg);
  color: var(--log-pre-color);
  font-family: var(--mono);
  font-size: 11.5px;
  line-height: 1.65;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  overflow-x: auto;
}

@media (max-width: 760px) {
  .sim-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 560px) {
  .sim-shell {
    padding: 22px 14px 44px;
  }

  .sim-header h1 {
    font-size: 19px;
  }

  .sim-grid {
    grid-template-columns: 1fr;
  }
}
</style>
