// 语义缓存收益测量：同一批问题跑两轮，看第二轮是否命中、延迟降多少。
//
// 用法：
//   node scripts/test-semantic-cache.mjs            # 默认 5 个问题 × 2 轮
//   node scripts/test-semantic-cache.mjs --rounds 8
//
// 需要后端(8080)与 AI 服务(8000)都在运行；AI 服务需使用真实模型，
// 因为 mock 回答不进缓存（模板内容没有复用价值）。

const args = Object.fromEntries(
  process.argv.slice(2).reduce((acc, cur, i, arr) => {
    if (cur.startsWith('--')) acc.push([cur.slice(2), arr[i + 1]]);
    return acc;
  }, []),
);

const API = process.env.API_BASE || 'http://127.0.0.1:8080/api/v1';
const AI = process.env.AI_BASE || 'http://127.0.0.1:8000';

// 第一轮：原始问法；第二轮：同义改写（考察"语义"命中，而非字面相同）
const PAIRS = [
  ['低血糖的时候应该怎么处理', '血糖低了该怎么办'],
  ['糖尿病人的运动频率建议', '糖尿病人多久运动一次比较好'],
  ['二甲双胍应该什么时候吃', '二甲双胍饭前吃还是饭后吃'],
  ['血糖仪测不准要怎么校准', '血糖仪不准了怎么调'],
  ['糖尿病足平时怎么护理', '糖尿病足日常护理要做什么'],
  ['可以吃西瓜吗', '西瓜能不能吃'],
  ['胰岛素针头能重复用吗', '胰岛素针头可以反复使用吗'],
  ['妊娠糖尿病产后需要复查吗', '妊娠糖尿病生完孩子还要复查吗'],
];

const ROUNDS = Number(args.rounds || 5);
const pairs = PAIRS.slice(0, ROUNDS);

function pct(list, p) {
  const s = [...list].sort((a, b) => a - b);
  return s[Math.min(s.length - 1, Math.floor((p / 100) * s.length))];
}

async function login() {
  const res = await fetch(`${API}/auth/patient/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ openId: 'demo-patient-1' }),
  });
  return (await res.json()).data.token;
}

async function ask(token, message) {
  const started = performance.now();
  const res = await fetch(`${API}/ai/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ message, clientMsgId: `cache-${Date.now()}-${Math.random().toString(36).slice(2, 8)}` }),
  });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);

  let ttft = null;
  let done = null;
  let buf = '';
  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  for (;;) {
    const { done: finished, value } = await reader.read();
    if (finished) break;
    buf += decoder.decode(value, { stream: true });
    if (ttft === null && /event:\s*delta/.test(buf)) ttft = performance.now() - started;
    const match = [...buf.matchAll(/event:\s*done\r?\ndata:\s*(\{[^\n]*\})\r?\n/g)].pop();
    if (match) {
      try {
        done = JSON.parse(match[1]);
      } catch {
        /* 忽略半包 */
      }
    }
  }
  return {
    total: performance.now() - started,
    ttft: ttft ?? performance.now() - started,
    cacheHit: Boolean(done?.cacheHit ?? done?.cache_hit),
    provider: done?.provider ?? '',
  };
}

async function stats() {
  try {
    const res = await fetch(`${AI}/v1/cache/stats`);
    return await res.json();
  } catch {
    return null;
  }
}

async function main() {
  const token = await login();
  console.log(`问题数 ${pairs.length}\n`);

  // 清空缓存，保证第一轮全部 miss
  try {
    await fetch(`${AI}/v1/cache`, { method: 'DELETE' });
  } catch {
    /* AI 服务未启动时由后续请求报错 */
  }

  const round1 = [];
  console.log('第一轮（原始问法）…');
  for (const [q] of pairs) {
    const r = await ask(token, q);
    round1.push(r);
    console.log(`  ${r.cacheHit ? 'HIT ' : 'MISS'}  ${Math.round(r.total)}ms  ${q}`);
  }

  const round2 = [];
  console.log('\n第二轮（同义改写）…');
  for (const [, paraphrase] of pairs) {
    const r = await ask(token, paraphrase);
    round2.push(r);
    console.log(`  ${r.cacheHit ? 'HIT ' : 'MISS'}  ${Math.round(r.total)}ms  ${paraphrase}`);
  }

  const hitLat = round2.filter((r) => r.cacheHit).map((r) => r.total);
  const missLat = [...round1, ...round2.filter((r) => !r.cacheHit)].map((r) => r.total);
  const hits = hitLat.length;
  const s = await stats();

  console.log('\n=== 结果 ===');
  console.log(`第二轮命中率    ${hits}/${round2.length} = ${(hits / round2.length * 100).toFixed(0)}%`);
  console.log(`未命中延迟      p50 ${pct(missLat, 50) | 0}ms  p95 ${pct(missLat, 95) | 0}ms  （走完整 RAG + LLM）`);
  if (hits > 0) {
    console.log(`命中延迟        p50 ${pct(hitLat, 50) | 0}ms  p95 ${pct(hitLat, 95) | 0}ms  （直接回放）`);
    const saved = pct(missLat, 50) - pct(hitLat, 50);
    console.log(`单次节省        ${saved | 0}ms（${((saved / pct(missLat, 50)) * 100).toFixed(1)}%）`);
  }
  if (s) {
    console.log(`服务端统计      entries=${s.entries} lookups=${s.lookups} hits=${s.hits} hit_rate=${s.hit_rate}`);
  }

  process.exit(hits > 0 ? 0 : 1);
}

main().catch((e) => {
  console.error('测试失败', e);
  process.exit(1);
});
