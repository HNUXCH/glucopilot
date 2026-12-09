<div align="center">

# GlucoPilot 糖航

**AI 驱动的糖尿病全周期管理平台**

从「血糖仪管理后台 + 小程序」到「AI 健康顾问 + 数据智能平台」的重构升级

[![CI](https://github.com/HNUXCH/glucopilot/actions/workflows/ci.yml/badge.svg)](https://github.com/HNUXCH/glucopilot/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-17-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3-6DB33F?logo=springboot&logoColor=white)
![Python](https://img.shields.io/badge/Python-3.12-3776AB?logo=python&logoColor=white)
![Vue](https://img.shields.io/badge/Vue-3.5-4FC08D?logo=vuedotjs&logoColor=white)

`Spring Boot 3.3` · `Java 17` · `Python 3.12` · `Vue 3` · `TypeScript` · `MyBatis-Plus` · `Redis` · `MySQL / H2`

</div>

---

## 项目截图

<table>
<tr>
<td width="50%"><b>患者端 · 首页</b><br/><img src="docs/images/patient-home.png" alt="患者端首页" /></td>
<td width="50%"><b>患者端 · 糖糖 AI 对话</b><br/><img src="docs/images/patient-ai-rag.png" alt="AI 对话" /></td>
</tr>
<tr>
<td><b>运营端 · 数据看板</b><br/><img src="docs/images/admin-dashboard.png" alt="运营看板" /></td>
<td><b>运营端 · AI 会话审计</b><br/><img src="docs/images/admin-ai-audit.png" alt="AI 会话审计" /></td>
</tr>
</table>

> 截图为真实运行状态（后端 + Python AI 服务 + 前端同时在线，数据来自演示库）。

---

## 一、这是什么

GlucoPilot 是作者本科实习项目「**糖健康管理平台 + 智糖精灵小程序**」的完整重构版。

原系统解决的是「患者买了血糖仪 → 在小程序上看数据 → 发帖交流 → 积分换礼」的业务闭环，
本质是一个**业务管理系统**。本次重制在保留全部业务能力的基础上，把它重新定位为：

> 规模：**20 张表 · 92 个 REST 接口 · 150 个 Java 文件 · 47 + 70 + 20 个测试 · 4 个 CI job**


> **一个能被 AI 听懂的健康数据平台** —— 患者的血糖数据不再是躺在数据库里的数字，
> 而是 AI 健康顾问可以实时查询、分析、并据此给出个性化建议的「上下文」。

升级的核心不是"加了一个聊天框"，而是三件事：

| 维度 | 原系统 | GlucoPilot |
|---|---|---|
| **数据价值** | 展示血糖数值与折线图 | TIR / GMI / CV 指标引擎 + 血糖预测 + 异常预警 |
| **AI 能力** | 调用通用模型接口（无上下文） | RAG 医学知识库 + Function Calling 查真实数据 + 长会话上下文压缩 + 评测闭环 |
| **工程质量** | 单体 CRUD | 异步 SSE 流式架构、并发闸门、熔断降级、全链路审计、指标观测 |
| **内容能力** | 纯文本发帖 | 图片上传（魔数校验 + 重编码清洗 + 内容去重 + 外链拦截） |

---

## 二、功能矩阵

### 患者端（移动 H5，原「智糖精灵」小程序）

| 模块 | 能力 |
|---|---|
| 首页 | 实时血糖环、达标率、今日概览、AI 入口、下拉刷新 |
| 血糖记录 | 手动录入（智能推断测量时段）、时间线、左滑删除、趋势/24h 分布/时段均值图表 |
| 健康报告 | 周报/月报：综合评分、TIR/GMI/CV、亮点/风险/行动建议 |
| **糖糖 AI** | 流式对话、工具调用可视化、知识库引用、上下文记忆、**语义缓存**、**两级工具规划**、**👍/👎 反馈**、降级兜底 |
| 糖友社区 | 发帖（**最多 9 张图**）、点赞、评论、话题、**AI 异步审核 + 补偿回扫** |
| 积分商城 | 积分流水、礼品兑换、订单管理 |
| 设备中心 | 扫码/输入 SN 绑定血糖仪、电量与固件状态、解绑 |
| 测糖提醒 | 自定义时间与星期、启停 |

### 运营端（Web 管理后台）

| 模块 | 能力 |
|---|---|
| 数据看板 | 患者/设备/记录/预警/AI 对话趋势、血糖分布、异常患者 TOP5 |
| 患者管理 | 检索、档案详情、7 天指标、启停账号 |
| 设备管理 | 全生命周期（SN、型号、固件、电量、在线状态、绑定/解绑、心跳） |
| 内容审核 | AI 预审队列、人工复核、驳回理由、审计留痕 |
| **AI 会话审计** | 全量对话还原：命中知识片段、工具调用链、首字延迟、token 消耗 |
| 知识库与评测 | 知识文档清单、检索测试、一键跑 80 条分难度 golden set 并产出 Recall@K / MRR / 拒答率 |
| 商城运营 | 商品 CRUD、订单状态流转 |
| 系统管理 | 操作审计日志、热配置（AI 开关 / 积分规则 / 阈值） |

---

## 三、整体架构

```
┌──────────────────────────────────────────────────────────────────────────┐
│                          接入层                                            │
│  web-patient (Vue3 + Vant)          web-admin (Vue3 + Element Plus)       │
│  移动端 H5 · 5174                   运营后台 · 5173                        │
└─────────────────────────────┬────────────────────────────────────────────┘
                              │ HTTPS / JWT（患者域、运营域双 Token）
┌─────────────────────────────▼────────────────────────────────────────────┐
│              glucopilot-server · Spring Boot 3.3（业务中台）                │
│                                                                            │
│  auth ─ patient ─ device ─ glucose ─ community ─ reward ─ alert ─ admin    │
│                          │                                                 │
│                     ┌────▼─────────────────────┐                           │
│                     │  ai · 对话编排与网关       │                           │
│                     │  · SSE 透传 / 异步落库     │                           │
│                     │  · 并发闸门 / 配额 / 熔断   │                           │
│                     │  · 上下文压缩 / 会话审计    │                           │
│                     └────┬─────────────────────┘                           │
│                          │                                                 │
│   MySQL 8 / H2 ◄─────────┤  Caffeine / Redis 缓存                          │
│   Micrometer 指标 ◄──────┘  内部 Tool API（/internal/v1/tools/**）           │
└──────────────────────────┼─────────────────────────────────────────────────┘
                           │ 内部令牌鉴权，SSE 流式
┌──────────────────────────▼─────────────────────────────────────────────────┐
│                    ai-service · Python FastAPI（AI 能力层）                 │
│                                                                            │
│  RAG        知识库 12 篇 / 46 chunks · BM25 + 向量混合检索 · RRF 融合        │
│  Agent      6 个工具 · 规则规划器 + LLM Function Calling                     │
│  Guard      意图识别 · 医疗免责 · 急症升级 · 越界拒答 · 注入检测              │
│  Forecast   GBDT 分位数回归 · 未来 2 小时血糖预测 + 低血糖风险                 │
│  Eval       golden set 80 条 · 分难度 · Recall@K / MRR / 忠实度 / 拒答        │
│  LLM        Provider：DeepSeek / OpenAI 兼容（运行时只走真实模型）            │
└────────────────────────────────────────────────────────────────────────────┘
```

**为什么拆成两个服务**：Java 擅长业务一致性（事务、鉴权、审计），Python 是 AI 生态的主场
（向量检索、模型推理、评测）。两者用**内部令牌 + 聚合后的健康数据**通信，
AI 服务永远拿不到手机号等敏感字段。

---

## 四、快速开始

### 前置要求

| 依赖 | 版本 | 说明 |
|---|---|---|
| JDK | 17+ | 后端 |
| Maven | 3.8+ | 后端构建 |
| Node.js | 18+ | 前端 |
| pnpm | 8+ | 前端包管理 |
| Python | 3.12 | AI 服务 |
| DeepSeek API Key | — | **AI 服务必填**，缺失时启动失败（不提供离线回答） |

> **不需要安装数据库**。默认使用 H2 文件数据库，首次启动自动建表并灌入演示数据
> （13 名患者 / 16 台设备 / 近 90 天约 4700 条血糖记录 / 18 篇社区帖子）。

### 🚀 一键启动（推荐）

双击根目录的 **`start-all.cmd`**，或在终端执行：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/start-all.ps1 -Open
```

脚本会按依赖顺序拉起四个进程，并逐个做健康检查（已启动的会自动跳过，可重复执行）。
**四个服务都在后台隐藏运行，不会弹出任何终端窗口**；启动完成后只留下两个浏览器页面，
脚本窗口本身也会在 3 秒后自动关闭（关闭它不影响服务）。


| 步骤 | 组件 | 地址 |
|---|---|---|
| 1 | 后端 Spring Boot | `http://127.0.0.1:8080` |
| 2 | AI 服务 FastAPI | `http://127.0.0.1:8000` |
| 3 | 运营端 | `http://127.0.0.1:5173` |
| 4 | 患者端 H5 | `http://127.0.0.1:5174` |

常用参数：

```powershell
scripts/start-all.ps1 -Open       # 启动后用 Edge 打开两个页面
scripts/start-all.ps1 -ResetDb    # 清空数据库，重新生成演示数据
scripts/start-all.ps1 -Rebuild    # 强制重新构建后端 jar
scripts/start-all.ps1 -Dev        # 前端改用 vite dev（需要 pnpm）
scripts/start-all.ps1 -SkipAi     # 只起后端与前端（AI 自动降级为本地规则）
```

停止：双击 **`stop-all.cmd`**，或 `scripts/stop-all.ps1`（按端口精确结束，不影响机器上其它进程）。

> 首次运行若 `server/target/glucopilot-server.jar` 不存在，脚本会自动执行 `mvn package`（约 1~2 分钟）。
> 前端默认托管已构建的 `dist`；若 `dist` 不存在会自动尝试 `pnpm build`，失败则可用 `-Dev`。

### 手动分步启动

<details>
<summary>展开：分步命令（想单独控制各组件时用）</summary>

#### 1. 后端

```bash
cd server
mvn -s ../maven-settings.xml -DskipTests package     # 国内加速可选，直接 mvn package 也可以
java -jar target/glucopilot-server.jar
```

启动完成：`http://127.0.0.1:8080`，接口文档：`http://127.0.0.1:8080/swagger-ui.html`

#### 2. AI 服务

```bash
cd ai-service
python -m venv .venv
.venv\Scripts\pip install -r requirements.txt        # Windows
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

默认 `LLM_PROVIDER=deepseek`，**必须配置 API Key**；缺配置时服务直接启动失败，不会静默降级成模板回答（降级只发生在运行时调用失败，且会标记 `degraded=true`）。
想用真实大模型，把 `ai-service/.env` 改成：

```ini
LLM_PROVIDER=deepseek
DEEPSEEK_API_KEY=sk-xxxxxxxx
```

（也支持 `LLM_API_KEY` / `OPENAI_API_KEY`；base_url 与 model 会自动取厂商默认值）

#### 3. 前端

```bash
cd web-admin && pnpm install && pnpm dev      # http://localhost:5173
cd web-patient && pnpm install && pnpm dev    # http://localhost:5174
```

</details>

### 演示账号

| 端 | 账号 | 密码 / 说明 |
|---|---|---|
| 运营端 | `admin` | `admin123`（超级管理员） |
| 运营端 | `operator` | `operator123`（运营专员） |
| 运营端 | `auditor` | `auditor123`（审核员） |
| 患者端 | `demo-patient-1` | 免密，直接点「直接使用体验账号」 |

### 一键验证

```powershell
# 单元测试
cd server && mvn -B -ntp test                                  # Java 47 个
cd ai-service && .\.venv\Scripts\python.exe -m pytest tests  # Python 70 个
cd web-patient && pnpm test                                    # 前端 20 个（node:test）

# 端到端
powershell -ExecutionPolicy Bypass -File scripts/smoke.ps1     # 54 项接口冒烟
node scripts/test-upload.mjs                                   # 图片上传链路 11 项
node scripts/test-async-audit.mjs                              # 异步审核耗时对比
node scripts/test-feedback.mjs                                 # 反馈闭环 10 项
node scripts/test-agent-tools.mjs                              # 会话内工具复用
node scripts/test-stream-gate.mjs                              # 并发闸门拒绝语义

# 压测
node scripts/loadtest.mjs --scenario api --concurrency 32 --requests 640
node scripts/loadtest.mjs --scenario ai  --users 64 --concurrency 64 --requests 256
```

> 前端单测刻意没用 vitest：这里只需要测几个纯函数，Node 22 自带的 `node --test`
> 支持直接跑 TS（类型剥离），省掉一个 40MB 的依赖树，CI 里也就多一条命令。

---

## 五、关键设计

### 1. AI 对话管理：把「聊天」做成可运维的系统能力

大多数 AI Demo 只做到了「调一次接口、把 token 吐给前端」。真正上线会遇到的问题都在**对话之外**：

| 问题 | 本项目的解法 | 代码位置 |
|---|---|---|
| 长会话 token 爆炸 | **滚动摘要 + 滑动窗口**：超过 8 轮把旧消息压缩成摘要，只带摘要 + 最近 N 轮 | `ai/service/ContextBuilder.java` |
| 用户手抖重复提交 | **clientMsgId 幂等**：重复请求直接重放上次回答，不重复调用模型、不重复扣配额 | `ai/service/AiChatService.java:replay` |
| 成本失控 | token 记账 + 每日配额 + 每小时频控 + 全量会话审计可回溯 | `ai_conversation` / `ai_message` |
| 外部模型不稳 | **熔断器**（连续 5 次失败打开 30s）+ 本地规则降级回答 | `ai/support/AiCircuitBreaker.java` |
| 上下文越权 | sessionId 归属校验，A 用户拿不到 B 用户的会话 | `ConversationService.getOrCreate` |
| 无法复盘 | 每条回答都落库：命中的知识片段、工具调用链、首字延迟、token、provider | `ai_message` 表 |

**SSE 事件协议**（前端按此渲染）：

```
meta      → {sessionId, messageId}          建立会话
intent    → {intent: "DIET"}                异步补上意图分类
citation  → {docId, title, score, snippet}  知识库引用（可折叠展示）
tool      → {name, arguments, result, latencyMs}  工具调用（可显示"已查询：近7天血糖"）
delta     → {text}                          正文增量
done      → {latencyMs, firstTokenMs, provider, degraded}  收尾
error     → {code, message}                 异常
```

### 2. 高并发设计：SSE 是长连接，绝不能在 Tomcat 线程上读

这是本项目最重要的工程决策。一条 SSE 连接会持续 3~30 秒，如果直接在 Controller 里读下游流，
**200 并发就会把 Web 容器线程池打满，导致所有普通接口一起排队**。

```
HTTP 请求（Tomcat 线程，~1ms）
  1. 校验 AI 开关 → 每小时限流 → 每日配额
  2. 会话获取/创建（越权校验）
  3. StreamGate.tryAcquire：全局配额 200（Redis 分布式）+ 每用户互斥 1 → 失败立刻 429，不排队
  4. 创建 SseEmitter 并立即返回 —— Tomcat 线程释放
        ↓
工作线程（aiStreamExecutor，核心 32 / 最大 256 / 小队列）
  5. 幂等检查 → 用户消息落库 → 组装上下文
  6. 调用 Python SSE，逐事件转发
  7. 熔断/异常 → 本地规则降级（仍给可用答案）
  8. 助手消息落库 → done 事件 → 释放闸门
```

配套措施：
- **Micrometer 指标**：`ai.stream.active`（实时并发）、`ai.stream.ttft`（首字延迟分位）、`ai.stream.rejected`（闸门拒绝数）
- **背压**：闸门失败立刻拒绝而非排队 —— 排队会让首字延迟不可控，交互式场景体验更差
- **优雅降级**：AI 服务整体不可用时仍返回结构化健康建议，功能可用性不随外部依赖波动

> 压测还暴露并修复了一个隐蔽缺陷：**Spring Security 会对 SSE 的 ASYNC 派发再次鉴权**，
> 此时 SecurityContext 已随初始线程清理，导致"响应已提交却抛 AccessDeniedException"，
> 客户端表现为连接被掐断。修复方式是放行 `DispatcherType.ASYNC/ERROR/FORWARD`。
> 详见 [docs/performance.md](docs/performance.md)。

### 3. 指标引擎：把血糖数值变成临床可解释的结论

| 指标 | 含义 | 目标 |
|---|---|---|
| **TIR** | 3.9~10.0 mmol/L 时间占比 | > 70% |
| **TBR / TAR** | 低于 / 高于目标范围占比 | TBR < 4% |
| **GMI** | 3.31 + 0.02392 × 平均血糖(mg/dL)，等效糖化 | — |
| **CV** | 标准差 / 均值，波动性 | < 36% |
| **综合评分** | 0.6×TIR + 0.25×波动分 + 0.15×低血糖分 | 0~100 |

### 4. 内容审核：规则 + 模型两段式

- **规则层**（零延迟）：医疗广告导流、绝对化疗效、手机号、站外链接、辱骂违法 → 直接拦截或转人工
- **模型层**（可选）：OpenAI 兼容接口输出 `{risk, reason, action}`，3s 超时自动降级为规则结果
- **融合策略**：两层取更严格 —— 模型只能加重、不能豁免本地规则命中

### 5. Agent 工具：规则兜底 + LLM 补充，结果还要复用

Agent 最容易出两种问题：**该查的没查**（靠模型自觉不可靠）和**同一个数据反复查**（浪费延迟）。

**两级规划：规则先出草稿，LLM 再补**

```
规则规划器（微秒级）              LLM 规划器（可选，超时 2s）
   业务约束硬编码                    能识别多跳意图
        │                                  │
        └──────────► 合并（取并集，上限 4）◄─┘
                          │
                    失败的兜底路径
```

合并而不是替换的原因：规则是从业务约束推出来的（"出现具体血糖值就该查近期读数"），
**LLM 偶尔会漏**；但只信规则又会丢掉 LLM 才能识别的多跳意图。所以取并集，
LLM 的顺序优先，再补规则独有的，最后按 `agent_max_tools` 截断。

`agent.tool_plan` 日志会带 `source=rule|rule+llm`，规划超时降级记
`agent.tool_plan_llm_timeout`，不会让规划拖慢首字。

**工具结果复用：同一会话 60 秒内不重复打 Java**

用户围绕血糖连问三句（"最近怎么样" → "空腹呢" → "餐后呢"），
每轮都会调 `get_glucose_summary` + `get_recent_readings`，而这些数据几十秒内不会变。

- 键 = `会话ID + 工具名 + 参数`（参数稳定序列化，顺序无关）
- 只缓存**读**工具，`create_glucose_reminder` 这类写操作永不缓存
- 失败结果不缓存，TTL 60 秒，LRU 上限 256
- 命中时 `latency_ms=0` 且 SSE 里 `cached: true`，前端与审计都能看到

**实测**（同一会话连问三句，真实 DeepSeek）：

| 轮次 | 工具调用 | 命中 |
|---|---|---|
| 第 1 句 | 3 次（9~12ms） | 0 |
| 第 2 句 | 3 次 | 1 |
| 第 3 句 | 3 次（全部 0ms） | 3 |
| **合计** | **9 次** | **4 次（44%）** |

> 44% 的工具调用直接省掉了 Java 往返。这个数字会随对话轮次上升——
> 聊得越久，重复查询越多。

### 6. 语义缓存：重复的知识型提问不再调用模型

缓存一条回答能省 2~3 秒和一次模型调用，但**不能什么都缓存**：
"我最近血糖怎么样"依赖实时数据，缓存它等于给用户过期建议。

**能缓存的判定**（四个条件同时满足才复用）：

| 条件 | 原因 |
|---|---|
| 规划器没有选中「随时间变化」的工具 | 血糖汇总/读数/预警/提醒的结果会变 |
| 意图不是 `OFF_TOPIC` / `EMERGENCY` | 急救指引必须按当前描述给，不能套模板 |
| 同一**患者作用域** | 个性化答案（目标范围、体重）不跨患者复用 |
| 同一**首条引用文档** + 向量相似度 ≥ 0.80 | 同一考点 + 语义接近，才算同一个问题 |

**命中后的表现**：直接按 SSE 事件序列回放缓存答案（分块吐字），
`done` 事件带 `cacheHit: true` 与相似度，Java 侧把它透传给前端并计入审计。

**实测**（8 组同义改写，真实 DeepSeek）：

| 指标 | 数值 |
|---|---|
| 未命中（走完整 RAG + LLM） | P50 **2970ms** / P95 3847ms |
| 命中（直接回放） | P50 **22ms** / P95 22ms |
| 单次节省 | **99.2%** |
| 第二轮命中率 | 2/8（hash_tfidf 下） |

> **为什么命中率只有 25%**：当前用的是 `hash_tfidf`（词袋哈希），同义改写的余弦相似度
> 只有 0.78~0.85，擦着阈值。换成真实 embedding 后向量空间更稠密，命中率会显著提高，
> 阈值也可以上调到 0.90+。这是缓存质量的上限由**向量质量**决定的典型例子。

**扩展点**：`SemanticCache` 是进程内 LRU + TTL（零依赖、单次查找 < 0.1ms），
多实例共享时换 Redis 即可；`GET /v1/cache/stats`、`DELETE /v1/cache` 提供观测与清理。

### 7. 反馈闭环：把线上的「点踩」变成可回归的用例

评测集不能是静态的。用户点踩就是最真实的 badcase 来源，但**收集情绪没有意义，
能转化成用例才有**。

```
用户点踩(带原因) → ai_feedback 落库 → 运营端看到分布
                                    → 导出评测草稿(问题 + 命中文档)
                                    → 人工补 must_include → 并入 golden set
```

四个设计点：

| 设计 | 原因 |
|---|---|
| `UNIQUE(message_id, patient_id)` + upsert | 一人一票，改主意时覆盖而不是刷屏 |
| 只能评价自己的会话 | 否则可以按 messageId 探测别人的回答内容 |
| 原因用枚举而不是自由文本 | 自由文本没法做分布统计 |
| 导出只给「问题 + 命中文档」 | 点踩只说明"不好"，没告诉我们应该答什么，`must_include` 必须人工补 |

**实测**（`scripts/test-feedback.mjs`，10 项全过）：

```
对话 → messageId=26 → 点赞 → 改判点踩(WRONG_FACT) → 运营端可见
→ 样本带回问题原文与引用 ["kb-010","kb-012","kb-003"]
→ 统计 total=1 bad=1 reasons=[{WRONG_FACT:1}] → 导出草稿成功
```

### 8. 内容审核改成异步：接口不再等模型

原来的发帖流程是「落库 PENDING → 同步调审核 → 回写状态」，接口耗时直接等于审核耗时。
审核模型层开启后单次最长 3 秒（`MODEL_TIMEOUT_MS`），用户点完发布要干等。

改成事件驱动：

```
发帖请求 ──► INSERT PENDING ──► publishEvent ──► 立即返回（实测 P50 15ms）
                                      │
                        事务提交后（AFTER_COMMIT）
                                      ▼
                           moderationExecutor 异步审核
                                      │
                     PUBLISHED / REJECTED ──► 通过才发积分
```

三个关键决策：

1. **`@TransactionalEventListener(AFTER_COMMIT)` 而不是普通监听器** ——
   普通监听器在事务提交前触发，事务一旦回滚，审核线程可能已在处理一条不存在的帖子。
2. **线程池用 AbortPolicy 而不是 CallerRuns** —— CallerRuns 会把任务顶回调用线程，
   等于悄悄退化成同步；宁可拒绝，让帖子停在 PENDING。
3. **加 `ModerationSweeper` 补偿** —— 线程池拒绝、进程重启、模型超时都会让帖子卡在
   PENDING。每 60 秒扫描「超过 2 分钟仍在 PENDING」的帖子重新送审，
   审核方法内部再校验状态，所以重复执行是安全的。

> 诚实说明：本地规则审核只要 1~3ms，所以在这个演示环境里接口耗时的改善不明显；
> 真正的收益是**审核耗时不再进入请求路径** —— 一旦开启模型审核（最长 3s），
> 发帖接口的 P50 依然是 15ms 量级。
### 9. 数据一致性：积分与库存

- 积分：`FOR UPDATE` 行锁 + 单条条件 UPDATE（`points_balance + delta >= 0`）+ `bizId` 幂等键
- 库存：单条 `UPDATE stock = stock - n WHERE stock >= n`，杜绝"先查后改"超卖
- 计数（点赞/评论/浏览）：单条原子自增，不做读-改-写

### 10. 并发闸门与慢客户端：从「单机信号量」到「跨实例配额」

原来的闸门是 JVM 里的 `Semaphore`：**多实例部署时每个实例各限各的**，
实际总并发 = 实例数 × 上限 —— 这是架构上最明显的天花板。

**抽象出 `StreamGate`，三种实现**

| 实现 | 适用 | 说明 |
|---|---|---|
| `LocalStreamGate` | 单实例 | 信号量 + 每用户计数，零依赖 |
| `RedisStreamGate` | 多实例 | Lua 脚本保证「判断 + 占用」原子；`INCR` + `EXPIRE` 做租约自愈 |
| `ResilientStreamGate` | 默认 | 优先 Redis，异常时**降级到本机**并计数 |

降级方向是有意选的：闸门是为了保护下游，但如果 Redis 抖动就拒绝所有请求，
就变成「保护下游导致业务不可用」。所以**失败即降级到本机限流**，
宁可配额不精确，也不让用户打不开对话。

Redis 侧用 Lua 而不是多条命令，是因为 `GET` + `INCR` 分开执行会出现竞态：

```lua
local cur = tonumber(redis.call('GET', KEYS[1]) or '0')
if cur >= tonumber(ARGV[1]) then return 0 end
if redis.call('EXISTS', KEYS[2]) == 1 then return 0 end   -- 同一用户已在开流
redis.call('INCR', KEYS[1]); redis.call('EXPIRE', KEYS[1], ARGV[2])
redis.call('SET', KEYS[2], '1', 'EX', ARGV[2])
return 1
```

`EXPIRE` 是给实例崩溃准备的：进程挂掉不会 DEL，靠租约到期自然归零。

**慢客户端背压**

`SseEmitter.send` 在客户端读得慢时会阻塞在 socket 缓冲区上，一个慢客户端
能占住工作线程直到超时。现在每次写入都计时，超过阈值（默认 800ms）就断开并打点
`ai.stream.slow_client`，把线程让给正常用户。

**观测**：`ai.stream.gate.distributed`（1=分布式）、`ai.stream.gate.degrade`（降级次数）、
`ai.stream.slow_client`、运行态 `GET /admin/ai/runtime` 里的 `gateMode`。

**实测**（本机无 Redis）

```
WARN  Redis 不可达，流式闸门退到本机模式（配额 200）；多实例部署会失去全局配额
✓ 串行请求正常放行             status=200
✓ 同一用户并发 3 条            statuses=429,200,429
✓ 配额释放后可再次对话         status=200
✓ 运行态暴露 gateMode          gateMode=local
```


---

## 六、性能实测

单机（Windows / JDK 17 / H2 文件库 / 8 核），数据来自 `scripts/loadtest.mjs`：

| 场景 | 并发 | 请求数 | 成功率 | 吞吐 | P50 | P95 | P99 |
|---|---|---|---|---|---|---|---|
| REST 混合读 | 32 | 640 | 100% | **789 QPS** | 30ms | 84ms | 115ms |
| AI 流式（全链路，1 个 AI worker） | 64 | 256 | **100%** | 24 QPS | 2.5s | 3.4s | 3.5s |
| 单用户并发开流 | 10 | 20 | 按设计限流 | — | — | — | 全部 429 |

AI 服务的横向扩展（直压 Python，排除 Java 与上游模型）：

| AI worker 数 | 并发 | 吞吐 | TTFT P50 | TTFT P95 |
|---|---|---|---|---|
| 1 | 64 | 98 QPS | 651ms | 673ms |
| **4** | 64 | **292 QPS** | 208ms | **308ms** |

**AI 质量**（80 条分难度 golden set，真实 DeepSeek，单次全量约 145 秒）：

| 指标 | 数值 | 说明 |
|---|---|---|
| Recall@5 | **0.9848** | 检索命中率，与模型无关 |
| MRR | **0.8952** | 首条命中的位次，区分"蒙对"和"真准" |
| 忠实度 | 0.9875 | 必备关键词覆盖率（无 NLI 时的代理指标） |
| 拒答准确率 | **1.0** | 8 条越界用例全部正确拒绝 |
| 工具调用准确率 | **1.0** | 7 条用例全部调到预期工具 |

> 这五项测的是**检索与规则**，换成真实模型后数值完全一致——它们衡量不了文笔。

> 瓶颈定位过程见 [docs/performance.md](docs/performance.md) §8：单进程 QPS 与并发无关地锁在 ~100，
> 延迟却随并发线性上升 —— 典型的 CPU 打满。加 worker 后 P95 首包降 54%。
> 启动脚本默认开 2 个 worker，`-AiWorkers 4` 可开到 4 个。

> AI 场景的总耗时主要来自真实模型的流式生成 + 3 次工具调用 + 2 次 RAG 检索，
> 分母是小规模知识库与本地推理，重点看**成功率与闸门行为**是否符合设计。

---

## 七、目录结构

```
suger-health/
├── server/                     # Spring Boot 业务中台（150 个 Java 文件 / 约 11k 行）
│   ├── src/main/java/com/glucopilot/
│   │   ├── auth/               # 双域 JWT 认证、登录风控
│   │   ├── patient/ device/    # 患者档案、血糖仪生命周期
│   │   ├── glucose/            # 血糖记录 + TIR/GMI/CV 指标引擎
│   │   ├── ai/                 # ★ AI 对话编排、SSE 网关、并发闸门、熔断、审计
│   │   ├── community/ reward/  # 社区（AI 审核）、积分商城
│   │   ├── alert/              # 预警规则引擎、测糖提醒
│   │   ├── file/               # 图片上传：魔数校验、重编码清洗、内容去重、匿名读取
│   │   ├── admin/ system/      # 看板聚合、审计日志、热配置
│   │   ├── common/             # 统一响应、异常、安全、缓存、限流、追踪
│   │   └── seed/               # 演示数据生成器
│   └── src/main/resources/db/schema.sql    # 20 张表
├── ai-service/                 # Python AI 服务（29 个文件 / 约 6k 行）
│   ├── app/rag/ agent/ guard/  # 混合检索、工具编排、安全护栏
│   ├── app/forecast/           # 血糖预测模型
│   ├── app/eval/               # golden set 与评测运行器
│   └── app/knowledge/          # 12 篇中文糖尿病医学知识
├── web-patient/                # 患者端 H5（Vue3 + Vant，15 个页面）
├── web-admin/                  # 运营端（Vue3 + Element Plus）
├── scripts/                    # 启动、冒烟、压测、上传与异步审核验证脚本
├── docs/                       # 架构、AI 对话、性能、API 契约
└── resume/                     # 简历文案与面试手册
```

---

## 八、文档索引

| 文档 | 内容 |
|---|---|
| [docs/request-lifecycle.md](docs/request-lifecycle.md) | **一次请求的完整时序图 + 职责表 + 三条异常分支** |
| [docs/api.md](docs/api.md) | 完整 REST / SSE 接口契约 |
| [docs/architecture.md](docs/architecture.md) | 分层架构、领域划分、数据模型、关键决策 ADR |
| [docs/ai-conversation.md](docs/ai-conversation.md) | **AI 对话管理深度解析**（上下文压缩、幂等、审计、降级） |
| [docs/performance.md](docs/performance.md) | **高并发设计与压测报告**（含踩坑复盘） |
| [docs/deployment.md](docs/deployment.md) | 本地一键启动、单机部署（systemd + Nginx）、可观测性 |
| [CHANGELOG.md](CHANGELOG.md) | 版本节点与本版完成的改动 |
| [docs/interview-notes.md](docs/interview-notes.md) | **23 问项目面试笔记**（来源/架构/数据库/AI/并发/难题/反思） |
| [resume/README.md](resume/README.md) | **简历项目描述 + 面试问答手册** |

---

## 九、后续规划

能力链路已经完整，后续**只在这三个方向继续投入**（其余方向边际收益低，暂缓）：

### 1. AI 对话
- **缓存跨实例共享**：SemanticCache 现在是进程内 LRU，多实例部署需换 Redis
- **多模型路由**：按成本/延迟在 DeepSeek 与备用模型间切换，并做 provider 维度配额
- **反馈自动入库**：目前点踩样本需人工确认后并入 golden set，可做半自动审核

### 2. Agent 工具
- **多步推理可视化**：目前工具链只展示"调了什么"，可升级成带耗时的时序视图
- **工具失败自愈**：现在单工具失败即降级，可加一次有界重试 + 换参重试
- **工具结果的语义失效**：用户新建提醒后，60 秒 TTL 内仍可能读到旧数据，需按写操作主动失效

### 3. 高并发
- **滑动窗口限流**：现在是固定窗口计数，边界处会有 2 倍突发，可换 Redis ZSET 滑动窗口
- **自适应参数**：按 P95 首字延迟动态调整线程池与闸门阈值
- **慢客户端背压**：SSE 消费过慢时主动降级或断开，避免占用工作线程

---

## 十、已知限制

- 演示数据为算法合成（`GlucoseSeriesGenerator`），符合临床趋势但非真实患者数据
- 微信小程序登录简化为 openId 直登，生产需接入 `code2session`
- H2 为文件锁数据库，直接强杀进程可能导致下次启动只读；用 `start-all.ps1 -ResetDb` 重建即可
- 知识库为公开科普整理，**不构成医疗建议**，所有回答均附免责声明

---

<div align="center">

**GlucoPilot** · 让每一次血糖波动都被看见，也被理解

</div>
