#!/usr/bin/env node
/**
 * GlucoPilot 压测工具
 *
 * 两个场景：
 *   ai  —— 对 /api/v1/ai/chat 发起并发 SSE 流式请求，测首 Token 延迟、总耗时、事件完整率
 *   api —— 对常规 REST 接口做混合读压测，测吞吐与 P99
 *
 * 用法：
 *   node scripts/loadtest.mjs --scenario ai  --concurrency 50 --requests 200
 *   node scripts/loadtest.mjs --scenario api --concurrency 32 --requests 800
 *   node scripts/loadtest.mjs --scenario ai  --concurrency 120 --requests 240   # 观察限流/闸门表现
 *
 * 说明：
 *   - 纯 Node 内置模块，零依赖（Node 18+）
 *   - 每个请求都会记录 TTFT（首字节/首 delta）、总耗时、事件数、状态码
 *   - 输出 p50 / p95 / p99 与错误分布，便于写进简历与 README
 */

const args = parseArgs(process.argv.slice(2));
const BASE = args.base || 'http://127.0.0.1:8080';
const SCENARIO = args.scenario || 'ai';
const CONCURRENCY = Number(args.concurrency || 20);
const REQUESTS = Number(args.requests || 100);
const USERS = Number(args.users || 1);
const THINK_MS = Number(args.think ?? 10);
const TIMEOUT_MS = Number(args.timeout || 120000);

function parseArgs(argv) {
  const out = {};
  for (let i = 0; i < argv.length; i += 2) {
    const key = argv[i].replace(/^--/, '');
    out[key] = argv[i + 1];
  }
  return out;
}

async function login(openId) {
  const res = await fetch(`${BASE}/api/v1/auth/patient/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ openId }),
  });
  const json = await res.json();
  if (json.code !== 0) throw new Error(`登录失败: ${json.message}`);
  return json.data.token;
}

/** 从 JWT 载荷里取出主体 ID，用于校验「虚拟用户是否唯一」。 */
function subjectOf(token) {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(Buffer.from(payload, 'base64').toString('utf8')).sub;
  } catch {
    return 'unknown';
  }
}

function percentile(sorted, p) {
  if (sorted.length === 0) return 0;
  const idx = Math.min(sorted.length - 1, Math.max(0, Math.ceil((p / 100) * sorted.length) - 1));
  return sorted[idx];
}

function summarize(name, values) {
  const sorted = [...values].sort((a, b) => a - b);
  const avg = sorted.reduce((a, b) => a + b, 0) / (sorted.length || 1);
  return {
    name,
    count: sorted.length,
    avg: Math.round(avg),
    p50: Math.round(percentile(sorted, 50)),
    p95: Math.round(percentile(sorted, 95)),
    p99: Math.round(percentile(sorted, 99)),
    min: Math.round(sorted[0] || 0),
    max: Math.round(sorted[sorted.length - 1] || 0),
  };
}

/** 单个 AI 流式请求 */
async function oneAiRequest(token, index) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  const started = performance.now();
  let ttft = 0;
  let deltas = 0;
  let sawDone = false;
  let sawError = false;
  let status = 0;
  let errorMessage = '';

  try {
    const res = await fetch(`${BASE}/api/v1/ai/chat`, {
      method: 'POST',
      signal: controller.signal,
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify({
        message: index % 3 === 0
          ? '我最近空腹血糖 7.8，早餐应该怎么吃？'
          : index % 3 === 1
            ? '我的血糖最近波动很大，需要做什么检查？'
            : '低血糖发作时应该怎么处理？',
        clientMsgId: `lt-${index}-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      }),
    });
    status = res.status;

    if (!res.ok) {
      const text = await res.text();
      errorMessage = text.slice(0, 120);
      return { ok: false, status, ttft: 0, total: performance.now() - started, deltas, sawDone, sawError, errorMessage };
    }

    const reader = res.body.getReader();
    const decoder = new TextDecoder('utf-8');
    let buffer = '';
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (ttft === 0) ttft = performance.now() - started;
      buffer += decoder.decode(value, { stream: true });
      const blocks = buffer.split('\n\n');
      buffer = blocks.pop() || '';
      for (const block of blocks) {
        const eventMatch = block.match(/^event:(\S+)/m);
        if (!eventMatch) continue;
        const name = eventMatch[1].trim();
        if (name === 'delta') deltas++;
        else if (name === 'done') sawDone = true;
        else if (name === 'error') sawError = true;
      }
    }
    const total = performance.now() - started;
    return { ok: sawDone && deltas > 0, status, ttft, total, deltas, sawDone, sawError, errorMessage };
  } catch (err) {
    return {
      ok: false,
      status,
      ttft: 0,
      total: performance.now() - started,
      deltas,
      sawDone,
      sawError,
      errorMessage: err.name === 'AbortError' ? 'timeout' : err.message,
    };
  } finally {
    clearTimeout(timer);
  }
}

/** 常规 REST 请求（混合读） */
const API_PATHS = [
  '/api/v1/glucose/summary?days=7',
  '/api/v1/glucose/trend?days=30',
  '/api/v1/glucose/hourly-distribution?days=30',
  '/api/v1/community/posts?page=1&size=10&sort=hot',
  '/api/v1/reward/mall',
  '/api/v1/alerts?page=1&size=10',
  '/api/v1/ai/conversations?page=1&size=10',
];

async function oneApiRequest(token, index) {
  const path = API_PATHS[index % API_PATHS.length];
  const started = performance.now();
  try {
    const res = await fetch(`${BASE}${path}`, { headers: { Authorization: `Bearer ${token}` } });
    const json = await res.json().catch(() => ({}));
    return {
      ok: res.ok && (json.code === 0 || json.code === undefined),
      status: res.status,
      total: performance.now() - started,
      errorMessage: res.ok ? '' : String(json.message || res.statusText),
    };
  } catch (err) {
    return { ok: false, status: 0, total: performance.now() - started, errorMessage: err.message };
  }
}

async function main() {
  console.log(`\n=== GlucoPilot 压测 · 场景=${SCENARIO} 并发=${CONCURRENCY} 请求=${REQUESTS} 用户数=${USERS} ===`);

  // 模拟真实的多用户并发：每个虚拟用户一个独立 Token
  // （后端的并发闸门是「全局 + 每用户互斥」，同一个 Token 并发会被正确限流为 429）
  const runId = Date.now().toString(36);
  const tokens = await Promise.all(
    Array.from({ length: USERS }, (_, i) => {
      // 默认全部使用一次性虚拟用户，避免历史上被打满每小时配额的演示账号干扰基准测试
      const openId = args.openId ? (i === 0 ? args.openId : `lt-${runId}-${i}`) : `lt-${runId}-${i}`;
      return login(openId).catch(() => null);
    })
  );
  const validTokens = tokens.filter(Boolean);
  if (validTokens.length === 0) throw new Error('全部用户登录失败，请确认后端已启动');

  console.log(`登录成功 ${validTokens.length} 个用户（去重主体 ${new Set(validTokens.map(subjectOf)).size} 个），准备发起 ${REQUESTS} 个请求……\n`);

  const results = [];
  const startedAll = performance.now();
  let dispatched = 0;

  // 每个 worker 固定绑定一个虚拟用户：模拟「一个用户在会话里连续提问」的真实行为。
  // 注意不要跨 worker 复用同一个 Token —— 后端对单用户做流式互斥，复用会得到 429（这是设计行为）。
  async function worker(workerIndex) {
    const token = validTokens[workerIndex % validTokens.length];
    let first = true;
    while (true) {
      const idx = dispatched++;
      if (idx >= REQUESTS) return;
      if (!first && THINK_MS > 0) {
        await new Promise((r) => setTimeout(r, THINK_MS));
      }
      first = false;
      results[idx] = SCENARIO === 'ai' ? await oneAiRequest(token, idx) : await oneApiRequest(token, idx);
    }
  }

  await Promise.all(Array.from({ length: Math.min(CONCURRENCY, REQUESTS) }, (_, i) => worker(i)));
  const elapsed = (performance.now() - startedAll) / 1000;

  const ok = results.filter((r) => r.ok);
  const failed = results.filter((r) => !r.ok);

  const res = {
    scenario: SCENARIO,
    concurrency: CONCURRENCY,
    requests: REQUESTS,
    users: validTokens.length,
    elapsedSeconds: Number(elapsed.toFixed(2)),
    qps: Number((REQUESTS / elapsed).toFixed(1)),
    successRate: Number(((ok.length / REQUESTS) * 100).toFixed(2)),
    success: ok.length,
    failed: failed.length,
  };

  if (SCENARIO === 'ai') {
    res.ttftMs = summarize('ttft', ok.map((r) => r.ttft));
    res.totalMs = summarize('total', ok.map((r) => r.total));
    res.avgDeltas = Number((ok.reduce((a, r) => a + r.deltas, 0) / (ok.length || 1)).toFixed(1));
  } else {
    res.latencyMs = summarize('latency', results.map((r) => r.total));
  }

  const errorBuckets = {};
  for (const r of failed) {
    const msg = (r.errorMessage || '').replace(/\s+/g, ' ');
    const shortMsg = msg.length > 40 ? msg.slice(0, 40) + '…' : msg;
    const key = `HTTP ${r.status} ${shortMsg}`.trim();
    errorBuckets[key] = (errorBuckets[key] || 0) + 1;
  }
  res.errors = errorBuckets;

  console.log(JSON.stringify(res, null, 2));

  if (Object.keys(errorBuckets).length > 0) {
    console.log('\n失败分布：');
    for (const [k, v] of Object.entries(errorBuckets)) {
      console.log(`  ${String(v).padStart(4)} × ${k}`);
    }
  }
  console.log('');
}

main().catch((err) => {
  console.error('压测失败:', err);
  process.exit(1);
});
