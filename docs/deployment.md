# 部署指南

## 1. 本地开发（零依赖）

默认使用 H2 文件数据库，不需要安装 MySQL / Redis。

### 一键启停

```powershell
# 双击根目录 start-all.cmd，或：
powershell -ExecutionPolicy Bypass -File scripts/start-all.ps1 -Open

# 停止（双击 stop-all.cmd，或）
powershell -ExecutionPolicy Bypass -File scripts/stop-all.ps1
```

`start-all.ps1` 参数：

| 参数 | 作用 |
|---|---|
| `-Open` | 启动后用 Edge 打开患者端与运营端 |
| `-ResetDb` | 清空数据库，重新生成演示数据 |
| `-Rebuild` | 强制重新构建后端 jar |
| `-Dev` | 前端改用 vite dev（需要 pnpm） |
| `-SkipAi` | 只起后端与前端，AI 自动降级 |

脚本会逐个做健康检查并输出访问地址；已启动的组件自动跳过，可重复执行。
四个服务进程均为**后台隐藏运行**（无终端窗口），启动后只弹出两个前端页面。

> ⚠️ **H2 是文件数据库**，首次启动会自动建表并灌入演示数据（约 2 秒）。
> 若遇到 `The database is read only`，说明上次是被强制结束的，
> 用 `start-all.ps1 -ResetDb` 重建即可。

### 只启后端

```powershell
powershell -ExecutionPolicy Bypass -File scripts/dev-server.ps1 start
powershell -ExecutionPolicy Bypass -File scripts/dev-server.ps1 status
powershell -ExecutionPolicy Bypass -File scripts/dev-server.ps1 stop
```

前端单独开发：

```bash
cd web-admin   && pnpm install && pnpm dev     # http://localhost:5173，代理 /api → 8080
cd web-patient && pnpm install && pnpm dev     # http://localhost:5174
```

---

## 2. 单机部署

三个进程：Java 后端、Python AI 服务、Nginx（托管两个前端 dist 并反代 `/api`）。
建议顺序：先装 MySQL + Redis → 起后端 → 起 AI 服务 → 配 Nginx。

### 2.1 后端

```bash
cd server
mvn -DskipTests package

# 必需：这两个密钥没有安全默认值，生产必须显式传入
export APP_JWT_SECRET="$(openssl rand -base64 48)"
export APP_INTERNAL_TOKEN="$(openssl rand -hex 24)"

java -jar target/glucopilot-server.jar \
  --spring.profiles.active=mysql \
  --spring.datasource.url=jdbc:mysql://127.0.0.1:3306/glucopilot \
  --spring.datasource.username=glucopilot \
  --spring.datasource.password='<db-password>' \
  --app.ai.base-url=http://127.0.0.1:8000
```

Systemd 单元（`/etc/systemd/system/glucopilot.service`）：

```ini
[Unit]
Description=GlucoPilot Server
After=network.target mysql.service redis.service

[Service]
User=glucopilot
WorkingDirectory=/opt/glucopilot/server
EnvironmentFile=/opt/glucopilot/server.env
ExecStart=/usr/bin/java -Xmx512m -XX:MaxMetaspaceSize=160m \
          -jar /opt/glucopilot/server/glucopilot-server.jar
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
```

`server.env` 里放 `APP_JWT_SECRET`、`APP_INTERNAL_TOKEN`、`APP_AI_BASE_URL`、
`MYSQL_*` 等变量，权限设成 `600`。

### 2.2 AI 服务

```bash
cd ai-service
python -m venv .venv && .venv/bin/pip install -r requirements.txt
.venv/bin/uvicorn app.main:app --host 127.0.0.1 --port 8000 --workers 4
```

> **必须开多 worker**。单进程吞吐上限约 100 QPS（CPU 密集，GIL 限制），64 并发下 P95
> 首包 673 ms；4 进程实测 292 QPS、P95 308 ms。每进程各持一份知识库索引与预测模型，
> 约 200 MB 内存 —— 2 GiB 内存的机器开 2 个 worker 即可。详见
> [performance.md](performance.md) §8。

`ai-service/.env` 里配置 `LLM_PROVIDER` 与 `DEEPSEEK_API_KEY`（或 `LLM_API_KEY`）。
`INTERNAL_TOKEN` 必须与后端 `APP_INTERNAL_TOKEN` 一致，否则 Java ↔ Python 调用会被拒。

### 2.3 前端

```bash
cd web-admin   && pnpm install && pnpm build   # 产出 dist/
cd web-patient && pnpm install && pnpm build
```

Nginx 关键配置：

```nginx
server {
    listen 80;
    server_name _;

    # 患者端
    root /var/www/glucopilot/patient;
    index index.html;
    location / { try_files $uri $uri/ /index.html; }

    # 运营端（挂在 /admin/ 下）
    location /admin/ {
        alias /var/www/glucopilot/admin/;
        try_files $uri $uri/ /admin/index.html;
    }

    # 后端接口
    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;

        # SSE 必须关缓冲，否则流式回答会一次性吐出
        proxy_buffering off;
        proxy_cache off;
        proxy_read_timeout 300s;
        add_header X-Accel-Buffering no;
    }

    gzip on;
    gzip_types text/css application/javascript application/json image/svg+xml;
}
```

### 2.4 关键环境变量

| 变量 | 说明 | 要求 |
|---|---|---|
| `APP_JWT_SECRET` | JWT 签名密钥（≥32 字节） | **必须设置**，无默认值 |
| `APP_INTERNAL_TOKEN` | Java ↔ Python 内部调用凭证 | **必须设置**，且两端一致 |
| `MYSQL_PASSWORD` | 数据库密码 | 必须设置 |
| `LLM_PROVIDER` | `deepseek` / `openai_compat`（`stub` 仅测试） | `deepseek` |
| `DEEPSEEK_API_KEY` | 真实模型 Key | 只放在服务器本地 `ai-service/.env` |

### 2.5 切换到 MySQL profile

`--spring.profiles.active=mysql` 会把数据源切到 MySQL、缓存从 Caffeine 切到 Redis。

表结构与唯一约束由 `spring.sql.init` 在启动时执行 `db/schema.sql`（`CREATE TABLE IF NOT EXISTS`，
幂等）。已有的 MySQL 库还需要手工执行一次 `db/mysql-indexes.sql` 补二级索引 —— 索引清单与
设计依据见 [performance.md](performance.md) §4.1。

---

## 3. 可观测性

| 端点 | 说明 | 权限 |
|---|---|---|
| `/actuator/health` | 健康检查 | 公开 |
| `/actuator/metrics` | 指标查询 | ADMIN |
| `/actuator/prometheus` | Prometheus 抓取 | ADMIN |

关键指标：

```
ai_stream_active              当前活跃 SSE 流
ai_stream_ttft_seconds        首 Token 延迟分位
ai_stream_duration_seconds    完整回答耗时分位
ai_stream_rejected_total      被闸门拒绝数
ai_stream_fallback_total      降级次数
ai_stream_success_total       成功次数
```

Prometheus 抓取配置示例：

```yaml
scrape_configs:
  - job_name: glucopilot
    metrics_path: /actuator/prometheus
    bearer_token: <ADMIN_JWT>
    static_configs:
      - targets: ["127.0.0.1:8080"]
```

> 生产更推荐在 Nginx 层做 IP 白名单，而不是把管理员 Token 写进抓取配置。

---

## 4. 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| 启动报 `The database is read only` | 极少数情况下 H2 文件被外部工具占用 | 删掉 `server/data` 目录重新生成（约 2 秒） |
| `/actuator/health` 503 | Redis 未启动但健康检查开启 | 本地已关闭 `management.health.redis.enabled`；生产请确保 Redis 可用 |
| AI 回答全部 `degraded: true` | Python 服务未启动或地址不对 | 检查 `APP_AI_BASE_URL`；查看 server 日志 `AI 调用失败` |
| SSE 一次性返回全部内容 | 反向代理开了缓冲 | 确认 `proxy_buffering off` 与 `X-Accel-Buffering: no` |
| 中文乱码 | 控制台编码或响应头编码 | 服务端已统一 UTF-8；Windows 控制台用 `chcp 65001` |
| Maven 命令含中文路径报错 | JDK 在 GBK 下解析参数 | 使用 `maven-settings.xml`（`${user.dir}` 相对路径），不要把中文路径写在命令行参数里 |
| 启动报 `Could not resolve placeholder 'APP_JWT_SECRET'` | 用了 mysql profile 但没导出密钥 | 按 §2.1 导出 `APP_JWT_SECRET` / `APP_INTERNAL_TOKEN` 后再启动 |
