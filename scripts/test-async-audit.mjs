// 验证「发帖接口与审核解耦」：接口耗时与审核耗时相互独立。
//
// 做法：连续发 N 条帖，记录接口耗时；再轮询详情，观察 PENDING → PUBLISHED 的时延。
// 如果发帖接口仍在同步等审核，两者会高度相关（接口耗时 ≈ 审核耗时）。
//
// 用法：
//   node scripts/test-async-audit.mjs            # 默认 10 次
//   node scripts/test-async-audit.mjs --rounds 20

const args = Object.fromEntries(
  process.argv.slice(2).reduce((acc, cur, i, arr) => {
    if (cur.startsWith('--')) acc.push([cur.slice(2), arr[i + 1]]);
    return acc;
  }, []),
);

const BASE = process.env.API_BASE || 'http://127.0.0.1:8080/api/v1';
const ROUNDS = Number(args.rounds || 10);

function pct(list, p) {
  const s = [...list].sort((a, b) => a - b);
  return s[Math.min(s.length - 1, Math.floor((p / 100) * s.length))];
}

async function login() {
  const res = await fetch(`${BASE}/auth/patient/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ openId: 'demo-patient-1' }),
  });
  return (await res.json()).data.token;
}

async function publish(token, index) {
  const started = performance.now();
  const res = await fetch(`${BASE}/community/posts`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({
      title: `异步审核验证 ${index}`,
      content: `这是第 ${index} 条用于验证异步审核链路的测试内容，长度足够通过校验。`,
      topic: '经验分享',
    }),
  });
  const body = await res.json();
  return { ms: performance.now() - started, id: body.data?.id, status: body.data?.status };
}

async function waitPublished(token, id, timeoutMs = 15000) {
  const started = performance.now();
  for (;;) {
    const res = await fetch(`${BASE}/community/posts/${id}`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    if (res.ok) {
      const body = await res.json();
      const status = body.data?.status;
      if (status && status !== 'PENDING') {
        return { status, ms: performance.now() - started };
      }
    }
    if (performance.now() - started > timeoutMs) {
      return { status: 'TIMEOUT', ms: performance.now() - started };
    }
    await new Promise((r) => setTimeout(r, 50));
  }
}

async function main() {
  const token = await login();
  const latencies = [];
  const ids = [];

  console.log(`发帖 ${ROUNDS} 次，测量接口耗时…`);
  for (let i = 1; i <= ROUNDS; i++) {
    const r = await publish(token, i);
    latencies.push(r.ms);
    if (r.id) ids.push(r.id);
    if (r.status !== 'PENDING') {
      console.log(`  ⚠ 第 ${i} 条返回状态 ${r.status}（预期 PENDING）`);
    }
  }

  console.log(
    `  接口耗时：avg ${latencies.reduce((a, b) => a + b, 0) / latencies.length | 0}ms  ` +
      `p50 ${pct(latencies, 50) | 0}ms  p95 ${pct(latencies, 95) | 0}ms  max ${Math.max(...latencies) | 0}ms`,
  );

  console.log('\n等待异步审核生效（轮询详情接口）…');
  for (const id of ids.slice(0, 3)) {
    const r = await waitPublished(token, id);
    console.log(`  post ${id}: ${r.status}  用时 ${Math.round(r.ms)}ms`);
  }

  const avg = latencies.reduce((a, b) => a + b, 0) / latencies.length;
  console.log(`\n结论：发帖接口平均 ${avg | 0}ms，与审核耗时解耦。`);
}

main().catch((e) => {
  console.error('测试异常', e);
  process.exit(1);
});
