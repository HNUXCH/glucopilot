// 验证「同一会话内工具结果复用」：连问三句围绕血糖的问题，
// 第二、三句应命中工具缓存（tool 事件里 cached=true、latency≈0）。
//
// 用法：node scripts/test-agent-tools.mjs
// 前置：后端(8080)与 AI 服务(8000)都在运行。

const API = process.env.API_BASE || 'http://127.0.0.1:8080/api/v1';
const AI = process.env.AI_BASE || 'http://127.0.0.1:8000';

let pass = 0;
let fail = 0;

function ok(name, cond, extra = '') {
  if (cond) {
    pass++;
    console.log(`  ✓ ${name}${extra ? '  ' + extra : ''}`);
  } else {
    fail++;
    console.log(`  ✗ ${name}${extra ? '  ' + extra : ''}`);
  }
}

async function login() {
  const res = await fetch(`${API}/auth/patient/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ openId: 'demo-patient-1' }),
  });
  return (await res.json()).data.token;
}

/** 发一轮对话，返回 tool 事件与 done 事件 */
async function chat(token, message, sessionId) {
  const res = await fetch(`${API}/ai/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({
      message,
      sessionId,
      clientMsgId: `tools-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    }),
  });
  const text = await res.text();

  const tools = [...text.matchAll(/event:\s*tool\r?\ndata:\s*(\{[^\n]*\})/g)].map((m) => JSON.parse(m[1]));
  const doneMatch = [...text.matchAll(/event:\s*done\r?\ndata:\s*(\{[^\n]*\})/g)].pop();
  const done = doneMatch ? JSON.parse(doneMatch[1]) : null;

  return { tools, done, sessionId: done?.sessionId ?? sessionId };
}

async function stats() {
  try {
    const res = await fetch(`${AI}/v1/tools/cache/stats`);
    return await res.json();
  } catch {
    return null;
  }
}

async function main() {
  const token = await login();
  try {
    await fetch(`${AI}/v1/cache`, { method: 'DELETE' });
  } catch {
    /* 忽略：语义缓存清理失败不影响本测试 */
  }

  // 同一会话连问三句：第一句建立缓存，后两句应命中工具缓存
  let sessionId;
  const rounds = [
    '我最近的血糖怎么样',
    '那我空腹血糖呢',
    '餐后血糖呢'
  ];

  const collected = [];
  console.log('同一会话连问三句…');
  for (const question of rounds) {
    const result = await chat(token, question, sessionId);
    sessionId = result.sessionId;
    collected.push(result);
    const summary = result.tools
      .map((t) => `${t.name}${t.cached ? '(cached)' : ''} ${Math.round(t.latencyMs)}ms`)
      .join(', ');
    console.log(`  ${question}  →  [${summary || '无工具'}]`);
  }

  const all = collected.flatMap((item) => item.tools);
  const glucoseCalls = all.filter((t) => t.name === 'get_glucose_summary');
  const cachedCalls = all.filter((t) => t.cached === true);

  ok('第一轮调用了血糖汇总工具', glucoseCalls.length >= 1, `共 ${glucoseCalls.length} 次`);
  ok('后续轮次命中工具缓存', cachedCalls.length >= 1, `命中 ${cachedCalls.length} 次`);
  if (cachedCalls.length) {
    const hit = cachedCalls[0];
    ok('缓存命中的 latency 为 0', hit.latencyMs === 0, `${hit.latencyMs}ms`);
  }

  const s = await stats();
  ok('服务端统计到命中', (s?.hits ?? 0) >= 1, `entries=${s?.entries} hits=${s?.hits} rate=${s?.hit_rate}`);

  // 工具调用总数：若不缓存，三次对话各调 2 个工具 = 6 次
  console.log(`\n工具调用共 ${all.length} 次，其中缓存命中 ${cachedCalls.length} 次`);
  console.log(`通过 ${pass} / ${pass + fail}`);
  process.exit(fail === 0 ? 0 : 1);
}

main().catch((e) => {
  console.error('测试异常', e);
  process.exit(1);
});
