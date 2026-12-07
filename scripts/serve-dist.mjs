#!/usr/bin/env node
/**
 * 零依赖静态服务器 + API 反向代理。
 *
 * 用途：在没有 Vite dev server 的环境（例如受限沙箱、或只想验证构建产物）里
 * 直接托管 `dist/`，并把 `/api` 转发到后端。**支持 SSE 流式透传**。
 *
 * 用法：
 *   node scripts/serve-dist.mjs --root web-admin/dist --port 5173 --proxy http://127.0.0.1:8080
 *   node scripts/serve-dist.mjs --root web-patient/dist --port 5174 --proxy http://127.0.0.1:8080
 */
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const args = {};
for (let i = 2; i < process.argv.length; i += 2) {
  args[process.argv[i].replace(/^--/, '')] = process.argv[i + 1];
}

const ROOT = path.resolve(args.root || 'dist');
const PORT = Number(args.port || 5173);
const PROXY = args.proxy || 'http://127.0.0.1:8080';

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.webp': 'image/webp',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
  '.map': 'application/json; charset=utf-8',
};

if (!fs.existsSync(ROOT)) {
  console.error(`[serve-dist] 目录不存在: ${ROOT}\n请先执行 pnpm build 生成 dist/`);
  process.exit(1);
}

// 启动即校验：ROOT 必须指向构建产物目录（含 index.html），且不能是项目源码目录。
const indexFile = path.join(ROOT, 'index.html');
if (!fs.existsSync(indexFile)) {
  console.error(`[serve-dist] ${ROOT} 下没有 index.html，请把 --root 指到 <项目>/dist`);
  process.exit(1);
}
try {
  const head = fs.readFileSync(indexFile, 'utf8');
  if (head.includes('/src/main.ts')) {
    console.error(
      `[serve-dist] 警告：${indexFile} 仍是开发版（引用 /src/main.ts）。\n` +
      `             请用构建产物目录，例如 --root web-admin/dist`,
    );
    process.exit(1);
  }
} catch {
  // 读不到就跳过这项检查
}

/** 带扩展名的请求按静态资源处理，缺失时返回 404，绝不回退到 index.html。 */
function looksLikeAsset(urlPath) {
  return /\.[a-z0-9]{1,8}$/i.test(urlPath);
}

const proxyTarget = new URL(PROXY);

function proxyRequest(req, res) {
  const startedAt = Date.now();
  const options = {
    hostname: proxyTarget.hostname,
    port: proxyTarget.port || 80,
    path: req.url,
    method: req.method,
    headers: { ...req.headers, host: proxyTarget.host },
  };
  const upstream = http.request(options, (upRes) => {
    const status = upRes.statusCode || 502;
    // 打印每个被代理的 API 请求，便于定位是哪一个接口把前端踢回登录页
    console.log(`[proxy] ${req.method} ${req.url} -> ${status} ${Date.now() - startedAt}ms`);
    res.writeHead(status, upRes.headers);
    upRes.pipe(res);        // 关键：pipe 而不是 buffer，SSE 才能逐块到达
  });
  upstream.on('error', (err) => {
    res.writeHead(502, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end(JSON.stringify({ code: 50200, message: `后端不可用: ${err.message}` }));
  });
  req.pipe(upstream);
}

const server = http.createServer((req, res) => {
  if (req.url.startsWith('/api') || req.url.startsWith('/actuator')) {
    proxyRequest(req, res);
    return;
  }

  const urlPath = decodeURIComponent(req.url.split('?')[0]);
  let filePath = path.join(ROOT, urlPath);

  // 防目录穿越
  if (!filePath.startsWith(ROOT)) {
    res.writeHead(403).end('Forbidden');
    return;
  }

  const exists = fs.existsSync(filePath) && !fs.statSync(filePath).isDirectory();

  if (!exists) {
    // 缺静态资源时返回 404，而不是把 index.html 当 JS/CSS 吐给浏览器 ——
    // 后者会表现为「页面白屏但没有任何错误提示」，极难排查。
    if (looksLikeAsset(urlPath)) {
      console.warn(`[serve-dist] 404 ${urlPath}`);
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end(`404 Not Found: ${urlPath}\n（若是 /src/*.ts，说明 --root 指向了源码目录而不是 dist）`);
      return;
    }
    // 其余路径按 SPA 路由回退到 index.html
    filePath = path.join(ROOT, 'index.html');
  }

  const ext = path.extname(filePath).toLowerCase();
  const headers = { 'Content-Type': MIME[ext] || 'application/octet-stream' };
  // 本地演示服务器统一不缓存。
  // 之前给静态资源设了 max-age=31536000, immutable，结果「改了前端但文件名没变」时，
  // 浏览器永远拿旧 chunk —— 表现为「代码改了但行为没变」，极难排查。
  headers['Cache-Control'] = 'no-store, must-revalidate';
  headers['Pragma'] = 'no-cache';
  res.writeHead(200, headers);
  fs.createReadStream(filePath).pipe(res);
});

server.listen(PORT, '127.0.0.1', () => {
  console.log(`[serve-dist] ${ROOT}`);
  console.log(`[serve-dist] http://127.0.0.1:${PORT}  (proxy /api -> ${PROXY})`);
});
