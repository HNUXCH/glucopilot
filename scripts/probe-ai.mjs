// 直压 Python AI 服务的 SSE 端点，绕开 Java 层与上游模型，用于定位瓶颈所在层。
//
// 为什么需要它：只压全链路时，分不清慢在 Java、网络还是 Python。
// 把这个探针和 loadtest.mjs 的结果并排看，就能判断是「哪一层」的容量问题。
// docs/performance.md §8 的多 worker 数据就是它测出来的。
//
// 用法：
//   node scripts/probe-ai.mjs                                  # 单进程 :8000，64 并发
//   node scripts/probe-ai.mjs --concurrency 16 --requests 64
//   node scripts/probe-ai.mjs --ports 8011,8012,8013,8014      # 多进程轮询，验证横向扩展
//
// 注意：请求体里 patient_id 传 null，跳过 Java 工具回调，测的是 Python 自身容量。

const args = Object.fromEntries(
  process.argv.slice(2).reduce((acc, cur, i, arr) => {
    if (cur.startsWith('--')) acc.push([cur.slice(2), arr[i + 1]]);
    return acc;
  }, []),
);

const CONCURRENCY = Number(args.concurrency || 64);
const REQUESTS = Number(args.requests || 256);
const PORTS = String(args.ports || args.port || 8000).split(',').map(Number);
let rr = 0;

const stats = [];
let idx = 0;

async function one() {
  const body = {
    session_id: null,
    patient_id: null,
    message: '我餐后血糖9.8，正常吗？',
    history: [],
  };
  const started = performance.now();
  let first = null;

  const res = await fetch(`http://127.0.0.1:${PORTS[rr++ % PORTS.length]}/v1/chat/stream`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buf = '';
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buf += decoder.decode(value, { stream: true });
    if (first === null && buf.includes('event:delta')) first = performance.now() - started;
  }
  return { ttft: first ?? performance.now() - started, total: performance.now() - started };
}

async function worker() {
  for (;;) {
    const i = idx++;
    if (i >= REQUESTS) return;
    try {
      stats.push(await one());
    } catch (e) {
      stats.push({ error: String(e) });
    }
  }
}

function pct(list, p) {
  if (!list.length) return 0;
  const s = [...list].sort((a, b) => a - b);
  return s[Math.min(s.length - 1, Math.floor((p / 100) * s.length))];
}

const avg = (a) => Math.round(a.reduce((x, y) => x + y, 0) / a.length);

const t0 = performance.now();
await Promise.all(Array.from({ length: CONCURRENCY }, worker));
const elapsed = (performance.now() - t0) / 1000;

const ok = stats.filter((s) => !s.error);
const ttft = ok.map((s) => s.ttft);
const total = ok.map((s) => s.total);

console.log(
  JSON.stringify(
    {
      ports: PORTS,
      concurrency: CONCURRENCY,
      requests: REQUESTS,
      ok: ok.length,
      failed: stats.length - ok.length,
      qps: +(ok.length / elapsed).toFixed(1),
      ttft: { avg: avg(ttft), p50: Math.round(pct(ttft, 50)), p95: Math.round(pct(ttft, 95)) },
      total: { avg: avg(total), p50: Math.round(pct(total, 50)), p95: Math.round(pct(total, 95)) },
    },
    null,
    2,
  ),
);
