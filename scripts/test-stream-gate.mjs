// 并发闸门验证：同一用户并发开流应被拒（429），串行则正常。
//
// 用法：node scripts/test-stream-gate.mjs
// 前置：后端(8080)与 AI 服务(8000)都在运行。

const API = process.env.API_BASE || 'http://127.0.0.1:8080/api/v1';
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

async function adminLogin() {
  const res = await fetch(`${API}/auth/admin/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: 'admin123' }),
  });
  return (await res.json()).data.token;
}

function chat(token, message, id) {
  return fetch(`${API}/ai/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ message, clientMsgId: id }),
  });
}

async function main() {
  const token = await login();
  const admin = await adminLogin();
  const stamp = Date.now();

  console.log('串行请求…');
  const single = await chat(token, '低血糖怎么办', `gate-single-${stamp}`);
  ok('串行请求正常放行', single.status === 200, `status=${single.status}`);
  await single.text();

  console.log('\n同一用户并发 3 条…');
  const results = await Promise.all([
    chat(token, '糖尿病人能运动吗', `gate-a-${stamp}`),
    chat(token, '糖尿病足怎么护理', `gate-b-${stamp}`),
    chat(token, '二甲双胍怎么吃', `gate-c-${stamp}`),
  ]);
  const statuses = results.map((r) => r.status);
  const accepted = statuses.filter((s) => s === 200).length;
  const rejected = statuses.filter((s) => s === 429).length;

  ok('只有 1 条被接受（每用户并发上限=1）', accepted === 1, `statuses=${statuses}`);
  ok('其余被 429 拒绝而不是排队', rejected === 2, `rejected=${rejected}`);

  // 释放被接受的流，避免影响后续
  await Promise.all(results.map((r) => r.text().catch(() => '')));

  console.log('\n等闸门释放后再发…');
  await new Promise((resolve) => setTimeout(resolve, 1500));
  const again = await chat(token, '可以吃西瓜吗', `gate-d-${stamp}`);
  ok('配额释放后可以再次对话', again.status === 200, `status=${again.status}`);
  await again.text();

  try {
    const runtimeRes = await fetch(`${API}/admin/ai/runtime`, {
      headers: { Authorization: `Bearer ${admin}` },
    });
    const runtime = (await runtimeRes.json()).data ?? {};
    ok('运行态暴露 gateMode', typeof runtime.gateMode === 'string',
      `gateMode=${runtime.gateMode} activeStreams=${runtime.activeStreams}`);
    ok('并发上限为 1 时运行态一致', runtime.maxConcurrentStreams >= 1,
      `max=${runtime.maxConcurrentStreams}`);
  } catch (e) {
    ok('运行态可读', false, String(e));
  }

  console.log(`\n通过 ${pass} / ${pass + fail}`);
  process.exit(fail === 0 ? 0 : 1);
}

main().catch((e) => {
  console.error('测试异常', e);
  process.exit(1);
});
