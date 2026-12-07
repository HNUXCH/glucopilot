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
日志在 `.build/logs/`。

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

## 2. 生产部署（Docker Compose）

> ⚠️ **状态说明**：本节的编排文件（`deploy/`）是参考实现，**尚未在真实服务器上跑通**，
> 开发机上也没有 Docker 环境验证过构建。它展示了完整的容器化思路（多阶段构建、
> healthcheck、Nginx 反代、环境变量注入），但如果你要真机部署，请按下面的资源评估
> 先做一次改造，并预留 1~2 小时排错。

```bash
cd deploy
cp .env.example .env      # 修改密码与密钥
docker compose up -d --build
```

启动后：

| 地址 | 内容 |
|---|---|
| `http://<host>/` | 患者端 |
| `http://<host>/admin/` | 运营端 |
| `http://<host>/api/` | 后端 API（Nginx 反代） |

拓扑：

```
          ┌──────────┐
  :80 ───►│  nginx   │──/api/──►┌────────┐        ┌──────────┐
          │  静态资源 │          │ server │───────►│  mysql   │
          └──────────┘          │  :8080 │───────►│  redis   │
                                └────┬───┘        └──────────┘
                                     │ 内部令牌 + SSE
                                     ▼
                                ┌──────────┐
                                │ ai-service│  :8000
                                └──────────┘
```

### 资源评估（重要）

五个容器同时跑，内存是硬约束。典型占用：

| 组件 | 典型 RSS | 说明 |
|---|---|---|
| `mysql:8.0` | 400–500 MB | 默认 buffer pool 128MB |
| `redis:7` | 20–40 MB | |
| `server`（JVM） | 450–650 MB | 默认堆 = 物理内存 1/4 |
| `ai-service` | 200–300 MB | sklearn + jieba + 检索索引常驻 |
| `web`（nginx） | 10 MB | |
| dockerd + 系统 | 230–370 MB | |
| **合计** | **1.3–1.9 GB** | |

因此：

- **2 GB 内存的机器**：必须加 2GB swap，并给每个服务设置 `mem_limit`
  （`mysql 512m / redis 128m / server 700m / ai 400m / web 64m`），
  JVM 加 `-Xmx384m -XX:MaxMetaspaceSize=128m`，MySQL 加 `--innodb-buffer-pool-size=96M`。
- **不要在低配服务器上构建镜像**：`Dockerfile.server` 里跑 Maven、`Dockerfile.ai` 里装
  numpy/scikit-learn，构建期峰值都超过 2 GB。正确做法是本地（或 CI）构建后推镜像仓库，
  服务器只 `docker compose pull`。
- **带宽**：3 Mbps 下首屏体验取决于前端产物是否 gzip。< 1 Mbps 建议直接上 CDN。

### 关键配置

| 环境变量 | 说明 | 生产建议 |
|---|---|---|
| `MYSQL_ROOT_PASSWORD` | 数据库密码 | 必须修改 |
| `APP_JWT_SECRET` | JWT 签名密钥（≥32 字节） | **必须更换** |
| `INTERNAL_TOKEN` | Java ↔ Python 内部调用凭证 | 必须更换 |
| `LLM_PROVIDER` | `mock` / `deepseek` / `openai_compat` | 按需 |
| `DEEPSEEK_API_KEY` | 真实模型 Key | 用密钥管理服务注入 |

> 另外：compose 里 `mysql` / `redis` 的 `ports` 是给本地调试用的，真机部署时请删掉这两行，
> 只保留 `web` 的 `80`，否则数据库会直接暴露在公网。

### 切换到 MySQL profile

`docker-compose.yml` 里 server 已通过 `--spring.profiles.active=mysql` 启动，
会自动连接 `mysql` 与 `redis` 服务，并把缓存从 Caffeine 切到 Redis。

表结构由 `spring.sql.init` 在启动时执行 `db/schema.sql`（`CREATE TABLE IF NOT EXISTS`，幂等）。

## 3. 单独部署各组件

### 后端（无 Docker）

```bash
cd server
mvn -DskipTests package
java -jar target/glucopilot-server.jar \
  --spring.profiles.active=mysql \
  --spring.datasource.url=jdbc:mysql://127.0.0.1:3306/glucopilot \
  --spring.datasource.username=root \
  --spring.datasource.password=xxx \
  --app.ai.base-url=http://127.0.0.1:8000
```

### AI 服务

```bash
cd ai-service
python -m venv .venv && .venv/bin/pip install -r requirements.txt
.venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8000 --workers 2
```

> 单进程是 CPU 密集型瓶颈（见 [performance.md](performance.md) §7），生产建议 `--workers` ≥ 2。
> 若使用多 worker，注意知识库索引会在每个进程各建一份（当前 46 个 chunk，内存占用可忽略）。

### 前端

```bash
cd web-admin && pnpm install && pnpm build   # dist/ 交给 Nginx
cd web-patient && pnpm install && pnpm build
```

## 4. 可观测性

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
      - targets: ["server:8080"]
```

> 生产更推荐在 Nginx 层做 IP 白名单（`deploy/nginx.conf` 已给出示例），
> 而不是把 Token 写进抓取配置。

## 5. 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| 启动报 `The database is read only` | 极少数情况下 H2 文件被外部工具占用 | 删掉 `server/data` 目录重新生成（约 2 秒） |
| `/actuator/health` 503 | Redis 未启动但健康检查开启 | 本地已关闭 `management.health.redis.enabled`；生产请确保 Redis 可用 |
| AI 回答全部 `degraded: true` | Python 服务未启动或地址不对 | 检查 `APP_AI_BASE_URL`；查看 server 日志 `AI 调用失败` |
| SSE 一次性返回全部内容 | 反向代理开了缓冲 | 确认 `proxy_buffering off` 与 `X-Accel-Buffering: no` |
| 中文乱码 | 控制台编码或响应头编码 | 服务端已统一 UTF-8；Windows 控制台用 `chcp 65001` |
| Maven 命令含中文路径报错 | JDK 在 GBK 下解析参数 | 使用 `maven-settings.xml`（`${user.dir}` 相对路径），不要把中文路径写在命令行参数里 |
