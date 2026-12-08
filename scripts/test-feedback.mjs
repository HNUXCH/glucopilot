// 反馈闭环端到端验证：点赞 → 改判点踩 → 运营端可见 → 可导出评测草稿。
//
// 用法：node scripts/test-feedback.mjs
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

async function json(res) {
  try {
    return await res.json();
  } catch {
    return null;
  }
}

async function patientLogin() {
  const res = await fetch(`${API}/auth/patient/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ openId: 'demo-patient-1' }),
  });
  return (await json(res)).data.token;
}

async function adminLogin() {
  const res = await fetch(`${API}/auth/admin/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: 'admin123' }),
  });
  return (await json(res)).data.token;
}

/** 发一条对话，返回 done 事件里的 messageId */
async function chat(token, message) {
  const res = await fetch(`${API}/ai/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ message, clientMsgId: `fb-${Date.now()}` }),
  });
  const text = await res.text();
  const match = [...text.matchAll(/event:\s*done\r?\ndata:\s*(\{[^\n]*\})/g)].pop();
  if (!match) return null;
  const done = JSON.parse(match[1]);
  return done.messageId ?? null;
}

async function feedback(token, messageId, body) {
  const res = await fetch(`${API}/ai/messages/${messageId}/feedback`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify(body),
  });
  return { status: res.status, body: await json(res) };
}

async function main() {
  const patient = await patientLogin();
  const admin = await adminLogin();
  console.log('登录完成\n');

  const messageId = await chat(patient, '糖尿病足平时怎么护理');
  ok('对话返回 messageId', typeof messageId === 'number' && messageId > 0, `messageId=${messageId}`);
  if (!messageId) process.exit(1);

  const up = await feedback(patient, messageId, { rating: 1 });
  ok('点赞成功', up.body?.code === 0 && up.body?.data?.rating === 1, `code=${up.body?.code}`);

  const down = await feedback(patient, messageId, { rating: -1, reason: 'WRONG_FACT', comment: '和指南不一致' });
  ok('改判点踩成功（同一消息覆盖）', down.body?.code === 0 && down.body?.data?.rating === -1, `reason=${down.body?.data?.reason}`);

  const tooLong = await feedback(patient, messageId, { rating: -1, reason: 'X'.repeat(40) });
  ok('非法原因被拒', tooLong.body?.code === 40000, `code=${tooLong.body?.code}`);

  const zero = await feedback(patient, messageId, { rating: 0 });
  ok('非法 rating 被拒', zero.body?.code === 40000, `code=${zero.body?.code}`);

  // 运营端
  const listRes = await fetch(`${API}/admin/ai/feedback?rating=-1&page=1&size=10`, {
    headers: { Authorization: `Bearer ${admin}` },
  });
  const list = await json(listRes);
  const records = list?.data?.records ?? list?.data ?? [];
  ok('运营端能看到点踩样本', Array.isArray(records) && records.length > 0, `count=${records.length}`);

  const first = records.find((item) => item.messageId === messageId);
  ok('样本带回了问题原文', Boolean(first?.question), `question=${(first?.question ?? '').slice(0, 20)}`);
  ok('样本带回了引用文档', Array.isArray(first?.retrievedDocs) && first.retrievedDocs.length > 0,
    JSON.stringify(first?.retrievedDocs ?? []));

  const statsRes = await fetch(`${API}/admin/ai/feedback/stats?days=7`, {
    headers: { Authorization: `Bearer ${admin}` },
  });
  const stats = (await json(statsRes))?.data;
  ok('统计返回好评率与原因分布', typeof stats?.goodRate === 'number',
    `total=${stats?.total} bad=${stats?.bad} reasons=${JSON.stringify(stats?.badReasons)}`);

  const draftRes = await fetch(`${API}/admin/ai/feedback/golden-drafts?limit=5`, {
    headers: { Authorization: `Bearer ${admin}` },
  });
  const drafts = (await json(draftRes))?.data ?? [];
  ok('可导出评测草稿', Array.isArray(drafts) && drafts.length > 0 && drafts[0].query, `count=${drafts.length}`);
  if (drafts.length) {
    console.log(`    草稿示例: ${JSON.stringify(drafts[0]).slice(0, 120)}…`);
  }

  console.log(`\n通过 ${pass} / ${pass + fail}`);
  process.exit(fail === 0 ? 0 : 1);
}

main().catch((e) => {
  console.error('测试异常', e);
  process.exit(1);
});
