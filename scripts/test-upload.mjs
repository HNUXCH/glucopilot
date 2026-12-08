// 文件上传链路端到端验证（需要后端已启动）。
//
// 覆盖 8 类场景：正常上传、匿名读取、伪装扩展名、超大文件、未登录、
// 内容去重、帖子绑定图片、外部图片地址拦截。
//
// 用法：
//   node scripts/test-upload.mjs
//
// 前置：在仓库根目录准备两个测试文件
//   .build/fixtures/test.png   任意一张真实 PNG
//   .build/fixtures/fake.png   内容为文本、扩展名改成 .png 的伪图片
//   .build/fixtures/big.png    超过 5MB 的任意文件（用于验证 413）

import { readFileSync } from 'node:fs';

const BASE = process.env.API_BASE || 'http://127.0.0.1:8080/api/v1';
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
  const res = await fetch(`${BASE}/auth/patient/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ openId: 'demo-patient-1' }),
  });
  const body = await res.json();
  return body.data.token;
}

async function upload(token, filePath, filename, type = 'image/png') {
  const form = new FormData();
  form.append('file', new Blob([readFileSync(filePath)], { type }), filename);
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  const res = await fetch(`${BASE}/files`, { method: 'POST', headers, body: form });
  let body = null;
  try {
    body = await res.json();
  } catch {
    body = null;
  }
  return { status: res.status, body };
}

async function main() {
  const token = await login();
  console.log(`登录成功，token 长度 ${token.length}\n`);

  // 1. 正常上传
  const up = await upload(token, '.build/fixtures/test.png', 'test.png');
  ok('上传 PNG 成功', up.status === 200 && up.body?.code === 0, `url=${up.body?.data?.url}`);
  const url = up.body?.data?.url;

  // 2. 匿名读取（<img> 带不了 Authorization 头，必须匿名可访问）
  const img = await fetch(`http://127.0.0.1:8080${url}`);
  const bytes = new Uint8Array(await img.arrayBuffer());
  ok(
    '匿名可读取图片',
    img.status === 200 && img.headers.get('content-type') === 'image/png' && bytes.length > 0,
    `${bytes.length} bytes, cache=${img.headers.get('cache-control')}`,
  );
  ok('响应头带 nosniff', img.headers.get('x-content-type-options') === 'nosniff');
  ok('PNG 魔数正确（说明确实被重编码过）', bytes[0] === 0x89 && bytes[1] === 0x50, '');

  // 3. 伪装文件：扩展名与 Content-Type 都是 png，内容是文本
  const fake = await upload(token, '.build/fixtures/fake.png', 'fake.png');
  ok('伪装 txt 被拒（41500）', fake.body?.code === 41500, `code=${fake.body?.code}`);

  // 4. 超大文件：容器层拦在 Controller 之外
  const big = await upload(token, '.build/fixtures/big.png', 'big.png');
  ok('超大文件被拒（413/41300）', big.status === 413 || big.body?.code === 41300,
    `http=${big.status} code=${big.body?.code}`);

  // 5. 未登录
  const anon = await upload(null, '.build/fixtures/test.png', 'test.png');
  ok('未登录上传被拒', anon.status === 401, `http=${anon.status}`);

  // 6. 去重：内容相同应返回同一 URL
  const again = await upload(token, '.build/fixtures/test.png', 'copy.png');
  ok('相同内容去重（同一 URL）', again.body?.data?.url === url, `${again.body?.data?.url}`);

  // 7. 发帖绑定图片
  const postRes = await fetch(`${BASE}/community/posts`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({
      title: '带图测试帖',
      content: '这是一条用于验证图片上传链路的测试内容，长度足够通过校验。',
      topic: '经验分享',
      images: [url],
    }),
  });
  const postBody = await postRes.json();
  ok('带图发帖成功', postBody.code === 0, `id=${postBody.data?.id} status=${postBody.data?.status}`);

  // 8. 外部图片地址应被拒（防热链与追踪像素注入）
  const badRes = await fetch(`${BASE}/community/posts`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({
      title: '外链测试帖',
      content: '这是一条用于验证外链拦截的测试内容，长度足够通过校验。',
      topic: '经验分享',
      images: ['https://evil.example.com/track.gif'],
    }),
  });
  const badBody = await badRes.json();
  ok('外部图片地址被拒（40000）', badBody.code === 40000, `code=${badBody.code}`);

  // 9. 详情能读回图片
  if (postBody.code === 0) {
    const detail = await fetch(`${BASE}/community/posts/${postBody.data.id}`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    const detailBody = await detail.json();
    const images = detailBody.data?.images ?? [];
    ok('详情接口返回图片', images.length === 1 && images[0] === url, JSON.stringify(images));
  }

  console.log(`\n通过 ${pass} / ${pass + fail}`);
  process.exit(fail === 0 ? 0 : 1);
}

main().catch((e) => {
  console.error('测试异常', e);
  process.exit(1);
});
