// 抓一次 AI 请求的 SSE 事件序列，用于观察链路与时延。
//
// 用法：
//   node scripts/trace-request.mjs
//   node scripts/trace-request.mjs "我最近空腹 7.8，早餐怎么吃"
//   node scripts/trace-request.mjs --limit 20 "问题"   # 只打印前 N 条 delta
//
// 前置：后端(8080)与 AI 服务(8000)均在运行。

const API = process.env.API_BASE || 'http://127.0.0.1:8080/api/v1';

const args = process.argv.slice(2);
let limit = Infinity;
let message = '我最近空腹 7.8，早餐怎么吃';

for (let i = 0; i < args.length; i++) {
  if (args[i] === '--limit') {
    limit = Number(args[i + 1]);
    i++;
  } else {
    message = args[i];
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

function preview(event, data) {
  if (event === 'delta') {
    try {
      return JSON.stringify(JSON.parse(data).text ?? '').slice(0, 40);
    } catch {
      return data.slice(0, 40);
    }
  }
  return data.length > 130 ? `${data.slice(0, 130)}…` : data;
}

async function main() {
  const token = await login();
  console.log(`问：${message}\n`);

  const started = performance.now();
  const res = await fetch(`${API}/ai/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ message, clientMsgId: `trace-${Date.now()}` }),
  });

  console.log(`HTTP ${res.status}   首包 ${Math.round(performance.now() - started)}ms\n`);
  if (!res.ok) {
    console.log(await res.text());
    process.exit(1);
  }

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let index = 0;
  let deltas = 0;

  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });

    let cut;
    while ((cut = buffer.indexOf('\n\n')) >= 0) {
      const block = buffer.slice(0, cut);
      buffer = buffer.slice(cut + 2);

      const ev = block.match(/event:\s*(\w+)/);
      const data = block.match(/data:\s*(\{[\s\S]*\})/);
      if (!ev) continue;

      const event = ev[1];
      index += 1;
      if (event === 'delta') {
        deltas += 1;
        if (deltas > limit) continue;
      }

      const t = String(Math.round(performance.now() - started)).padStart(5);
      console.log(`  ${t}ms  [${String(index).padStart(3)}] ${event.padEnd(9)} ${preview(event, data ? data[1] : '')}`);
    }
  }

  console.log(`\n共 ${index} 个事件，其中 delta ${deltas} 条`);
}

main().catch((e) => {
  console.error('抓取失败', e);
  process.exit(1);
});
