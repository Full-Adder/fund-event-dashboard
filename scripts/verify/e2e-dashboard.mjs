// 看板端到端验证：写入一组唯一事件 → 等待看板收敛 → 真实浏览器检查渲染/主题/响应式并截图。
// 依赖：本机已安装 Playwright（默认从 /usr/local/lib/node_modules 解析）与 Chrome；前后端已启动。
// 用法：node scripts/verify/e2e-dashboard.mjs   （可用 E2E_WEB_BASE / E2E_API_BASE / CHROME_PATH / PLAYWRIGHT_MODULE_DIR / E2E_SCREENSHOT_DIR 覆盖）
import { createRequire } from "node:module";
import path from "node:path";
import fs from "node:fs";

const require = createRequire(process.env.PLAYWRIGHT_MODULE_DIR || "/usr/local/lib/node_modules/");
const { chromium } = require("playwright");

const webBase = process.env.E2E_WEB_BASE || "http://127.0.0.1:5173";
const apiBase = process.env.E2E_API_BASE || "http://127.0.0.1:8080";
const chromePath = process.env.CHROME_PATH || "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
const shotDir = process.env.E2E_SCREENSHOT_DIR || path.resolve(process.cwd(), "docs/screenshots");
fs.mkdirSync(shotDir, { recursive: true });

const runId = Date.now().toString(36);
const user = "e2e_u_" + runId;
const order = "e2e_ord_" + runId;
const product = "F_E2E_" + runId;

function shanghaiIso(offsetSeconds) {
  const d = new Date(Date.now() + offsetSeconds * 1000);
  const parts = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Shanghai", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false }).formatToParts(d);
  const get = (t) => parts.find((p) => p.type === t).value;
  return get("year") + "-" + get("month") + "-" + get("day") + "T" + get("hour") + ":" + get("minute") + ":" + get("second") + "." + String(d.getMilliseconds()).padStart(3, "0") + "+08:00";
}

async function postJson(pathname, body) {
  const res = await fetch(apiBase + pathname, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
  const text = await res.text();
  if (!res.ok) throw new Error("POST " + pathname + " HTTP " + res.status + ": " + text);
  return text;
}

async function seed() {
  const orderBase = { userId: user, orderId: order, orderType: "BUY", productCode: product, orderAmount: "25000.00" };
  const statuses = [["PURCHASE", -8], ["PAYING", -7], ["PAY_SUCCESS", -6], ["BUY_CONFIRMED", -5]];
  for (const [toStatus, offset] of statuses) {
    await postJson("/api/v1/events/order-status", { ...orderBase, eventId: "e2e_" + runId + "_st_" + toStatus, eventTime: shanghaiIso(offset), toStatus });
  }
  await postJson("/api/v1/events/share-change", { eventId: "e2e_" + runId + "_sh_1", eventTime: shanghaiIso(-5), userId: user, orderId: order, productCode: product, direction: "BUY", shares: "1000.00" });
  await postJson("/api/v1/events/nav", { eventId: "e2e_" + runId + "_nav_1", eventTime: shanghaiIso(-1), productCode: product, nav: "1.2345" });
}

async function awaitDashboard() {
  const deadline = Date.now() + 15000;
  let last = null;
  while (Date.now() < deadline) {
    const res = await fetch(apiBase + "/api/v1/dashboard/" + encodeURIComponent(user) + "/getKanBan");
    const body = await res.json();
    last = body.data;
    const order0 = last && last.recentOrders && last.recentOrders[0];
    const h0 = last && last.holdings && last.holdings[0];
    if (order0 && order0.statusCode === "BUY_CONFIRMED" && h0 && h0.navAvailable && last.totalHoldingAmount === "1234.50") return last;
    await new Promise((r) => setTimeout(r, 150));
  }
  throw new Error("看板数据未在 15s 内收敛: " + JSON.stringify(last));
}

await seed();
const dashboard = await awaitDashboard();

const browser = await chromium.launch({ executablePath: chromePath, headless: true });
const errors = [];
const ctx = await browser.newContext({ viewport: { width: 1280, height: 1300 }, colorScheme: "light" });
const page = await ctx.newPage();
page.on("pageerror", (e) => errors.push("pageerror: " + e.message));
page.on("console", (m) => { if (m.type() === "error") errors.push("console: " + m.text()); });
await page.goto(webBase + "/dashboard/" + user);
await page.waitForSelector("text=" + product, { timeout: 15000 });
await page.waitForTimeout(600);
const text = await page.locator("body").innerText();
const checks = {
  hasProduct: text.includes(product),
  hasBuyConfirmed: text.includes("买入确认"),
  hasAmount: text.includes("1,234.50"),
  hasOrderAmount: text.includes("25,000.00"),
  hasDataUpdated: text.includes("数据更新于"),
};
await page.screenshot({ path: path.join(shotDir, "e2e-dashboard-light.png"), fullPage: true });
const themeBtn = page.locator(".theme-btn, button[aria-label*='夜晚'], button[aria-label*='日间']").first();
let themeToggle = "no-button";
if (await themeBtn.count()) {
  await themeBtn.click();
  await page.waitForTimeout(300);
  themeToggle = await page.evaluate(() => ({ theme: document.documentElement.getAttribute("data-theme"), stored: localStorage.getItem("fund-dashboard-theme") }));
  await page.screenshot({ path: path.join(shotDir, "e2e-dashboard-dark.png"), fullPage: true });
}
const overflow = await page.evaluate(() => ({ scrollWidth: document.documentElement.scrollWidth, innerWidth: window.innerWidth }));
await ctx.close();
const mctx = await browser.newContext({ viewport: { width: 390, height: 844 }, colorScheme: "dark" });
const mpage = await mctx.newPage();
const mErrors = [];
mpage.on("pageerror", (e) => mErrors.push("pageerror: " + e.message));
mpage.on("console", (m) => { if (m.type() === "error") mErrors.push("console: " + m.text()); });
await mpage.goto(webBase + "/dashboard/" + user);
await mpage.waitForSelector("text=" + product, { timeout: 15000 });
await mpage.waitForTimeout(500);
const mobile = await mpage.evaluate(() => ({ innerWidth: window.innerWidth, scrollWidth: document.documentElement.scrollWidth, theme: document.documentElement.getAttribute("data-theme") }));
const mobileHasAmount = (await mpage.locator("body").innerText()).includes("1,234.50");
await mpage.screenshot({ path: path.join(shotDir, "e2e-dashboard-mobile-dark.png"), fullPage: true });
await mctx.close();
await browser.close();

const result = { user, product, dashboard: { totalHoldingAmount: dashboard.totalHoldingAmount, status: dashboard.recentOrders[0].statusCode }, checks, themeToggle, overflow, mobile, mobileHasAmount, errors: errors.concat(mErrors) };
const pass = Object.values(checks).every(Boolean) && themeToggle.theme === "dark" && themeToggle.stored === "dark" && overflow.scrollWidth <= overflow.innerWidth && mobile.scrollWidth <= mobile.innerWidth && mobile.theme === "dark" && mobileHasAmount && result.errors.length === 0;
console.log(JSON.stringify({ pass, ...result }, null, 2));
process.exit(pass ? 0 : 1);
