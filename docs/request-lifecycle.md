# 一次 AI 请求的完整链路

以患者输入 **「我最近空腹 7.8，早餐怎么吃」** 为例，从点击发送到审计落库，
把四层（H5 → Java → Python → 回调 Java）走一遍，并给出三条异常分支。

> 文中时间点是 2026-12-09 在本机真实抓包的结果（DeepSeek 真实模型，非 mock）。

---

## 一、时序图

```
患者端            Java 网关               工作线程              Python AI             Java 内部接口
  │                  │                       │                     │                     │
  │ ① 生成 clientMsgId                     │                     │                     │
  │─── POST /api/v1/ai/chat ──────────────>│                     │                     │
  │                  │ ② 鉴权 + 限流(60/h) + 日配额(300)            │                     │
  │                  │ ③ StreamGate.tryAcquire(patientId)          │                     │
  │                  │    失败 → 429 直接返回                       │                     │
  │                  │ ④ new SseEmitter → 提交 aiStreamExecutor    │                     │
  │<── 200 (text/event-stream, 13ms) ──────│ ⑤ 线程立即释放        │                     │
  │                  │                       │                     │                     │
  │                  │                       │ ⑥ 幂等：clientMsgId  │                     │
  │                  │                       │    命中 → 重放(见分支1)                    │
  │                  │                       │ ⑦ 落库 user 消息 + 分配 sequence_no        │
  │                  │                       │ ⑧ ContextBuilder：摘要 + 最近 12 轮        │
  │<── meta {sessionId, messageId} 84ms ───│                     │                     │
  │                  │                       │─── POST /v1/chat/stream ──────────────────>│
  │                  │                       │                     │ ⑨ 意图分类 DIET(0.95)
  │                  │                       │                     │ ⑩ 安全评估(剂量/急症/注入)
  │<── intent {DIET} 164ms ────────────────│<── event: meta ─────│                     │
  │                  │                       │                     │ ⑪ RAG：BM25+向量+RRF
  │<── citation kb-001 (score 1.00) 168ms ─│<── event: citation ─│  top5 → 引用 2 条     │
  │<── citation kb-004 (0.797) 169ms ──────│                     │                     │
  │                  │                       │                     │ ⑫ 规则规划 + LLM 规划
  │                  │                       │                     │    (超时 2s → 回落规则)
  │                  │                       │                     │ ⑬ 工具执行(并发)      │
  │                  │                       │                     │────────────────────>│
  │                  │                       │                     │  profile/summary/   │
  │                  │                       │                     │  readings           │
  │                  │                       │                     │<── 200 ×3 ──────────│
  │<── tool ×3 2204ms ─────────────────────│<── event: tool ─────│                     │
  │                  │                       │                     │ ⑭ 组装 prompt + 调模型
  │<── delta 3304ms ───────────────────────│<── event: delta ────│                     │
  │<── delta ... (逐字) ───────────────────│<── ... ─────────────│                     │
  │                  │                       │                     │ ⑮ 合规后处理(剂量提示)
  │                  │                       │                     │ ⑯ 写语义缓存
  │                  │                       │<── event: done ─────│                     │
  │                  │                       │ ⑰ 落库 assistant 消息(意图/引用/工具链/  │
  │                  │                       │    token/耗时/provider) + 累计会话      │
  │<── done {messageId, latencyMs, cacheHit}│                     │                     │
  │                  │                       │ ⑱ 释放闸门(AtomicBoolean 保证一次)       │
  │                  │                       │ ⑲ 异步上下文压缩(不阻塞)                  │
```

**事件契约**（前端按此渲染，顺序固定）：

| 事件 | 载荷 | 产生方 |
|---|---|---|
| `meta` | `{sessionId, messageId, intent, injectionDetected}` | Java 建会话后立即发 |
| `intent` | `{intent}` | 首次分类结果（异步补发） |
| `citation` | `{docId, title, score, snippet}` | Python 检索后 |
| `tool` | `{name, arguments, result, latencyMs, cached}` | 每个工具一次 |
| `delta` | `{text}` | 模型逐字输出 |
| `done` | `{messageId, promptTokens, completionTokens, latencyMs, firstTokenMs, provider, degraded, cacheHit}` | Java 收尾 |
| `error` | `{code, message}` | 任一层失败 |

---

## 二、职责表

| # | 层 / 组件 | 唯一职责 | 关键实现 | 失败时的行为 |
|---|---|---|---|---|
| 1 | 患者端 `AiChatView.vue` | 生成 `clientMsgId`、发起 fetch、按事件渲染 | `useSse` + `utils/sse.ts` | 断线提示，可重试（复用同一 `clientMsgId`） |
| 2 | `AiChatController` | 鉴权、声明 `text/event-stream`、返回 emitter | `@PostMapping("/chat")` | 401/403 |
| 3 | `AiChatService`（请求线程） | 限流、闸门、建 emitter、**立即返回** | `rateLimiter` / `StreamGuard` / `aiStreamExecutor` | 限流→429；闸门满→429（不排队） |
| 4 | `AiChatService`（工作线程） | 幂等、落库、转发、收尾、释放 | `replay()` / `session.emit()` | 见三条分支 |
| 5 | `ContextBuilder` | 滚动摘要 + 最近 12 轮 + 3000 token 预算 | `context_summary` / `summarized_until` | 超预算则截断并多摘要一轮 |
| 6 | `AiClient` | 调 Python `/v1/chat/stream`，解析 SSE | OkHttp + 事件回调 | 抛 `AiServiceException` → 熔断计数 |
| 7 | Python `Orchestrator` | 编排：分类→安全→检索→规划→工具→生成→后处理 | `app/agent/orchestrator.py` | 内部异常 → 发 `error` + 兜底 `done` |
| 8 | `Retriever` | BM25 + 向量 + RRF 融合，返回 top5 | `app/rag/retriever.py` | 索引为空 → 空引用，不影响回答 |
| 9 | `ToolRegistry` / `JavaToolClient` | 校验工具名、并发执行、带内部令牌回调 | `app/agent/tools.py` | 单工具失败 → 该工具降级，其余继续 |
| 10 | `InternalToolController` | 校验 `X-Internal-Token`、读患者数据 | `/internal/v1/tools/**` | 令牌错→403；数据缺→空结果 |
| 11 | `ConversationService` | 消息落库、序号、累计 turn/token | `ai_message` / `ai_conversation` | 落库失败仅记日志，不影响已发送内容 |
| 12 | `StreamGate` | 跨实例并发配额 | `LocalStreamGate` / `RedisStreamGate` | Redis 异常 → 降级本机 |
| 13 | `AiCircuitBreaker` | 连续 5 次失败打开 30s | `ai/support/AiCircuitBreaker.java` | 打开期间直接走本地降级 |
| 14 | `ai_message` 表 | 审计：意图、引用、工具链、token、耗时 | `retrieved_chunks` / `tool_calls` | — |

---

## 三、三条分支

### 分支 1 · 重复提交（同一 `clientMsgId`）

**触发**：用户双击发送、网络重试、前端重连。

```
工作线程 ── findUserMessage(conversation, clientMsgId) ── 命中
   ├─ 不发任何请求给 Python，不产生新的 ai_message 行
   ├─ emit meta  {replayed: true}
   ├─ emit citation / delta  ← 从已落库的助手消息回放
   └─ emit done  {replayed: true, messageId: <原消息ID>}
```

**实现**：`AiChatService.replay()`，`clientMsgId` 在会话内唯一。

**注意点**：限流（60/h）和闸门在幂等检查**之前**，所以重放也会消耗一次配额。
这是刻意的——防止用重放绕过限流；代价是"重试也计数"。

### 分支 2 · 下游故障

分三种，行为不同：

| 故障 | 检测点 | 行为 | 用户看到 |
|---|---|---|---|
| Python 连不上 / 超时 | `AiClient` 抛 `AiServiceException` | 熔断计数 +1；`fallbackAnswerService` 生成规则回答，逐块发 `delta` | 正常回答，但 `degraded=true`，前端提示"本次由本地规则生成" |
| 熔断已打开 | `AiCircuitBreaker.allow()` | 不再请求 Python，直接降级 | 同上，且响应从 3s 降到 ~50ms |
| Python 内部异常 | `Orchestrator` 捕获 | 发 `error` 事件 + 兜底 `done{finishReason:error}` | 提示"AI 服务暂时不可用"，仍落库 |

熔断参数：连续 5 次失败 → 打开 30 秒 → 半开试探。

### 分支 3 · 客户端断连

**真实日志**（就是本文抓到的那次，脚本提前退出模拟断连）：

```
Java  DEBUG SseSession  SSE 会话关闭: 发送失败: ServletOutputStream failed to flush:
                        java.io.IOException: Connection reset
Python INFO  orchestrator  chat.cancelled  session_id=s-a39b...
```

**处理链路**：

```
emitter.send() 抛 IOException
   → SseSession.markClosed()（AtomicBoolean，只生效一次）
   → emit() 返回 false
   → 工作线程停止转发（不再消费 Python 流）
   → Python 侧连接断开，收到 CancelledError → 记录 chat.cancelled 并停止生成
   → 仍执行收尾：把已生成的部分回答落库 + 释放闸门（AtomicBoolean 保证只释放一次）
```

**为什么要落库部分回答**：用户刷新页面后还能看到已经看到的内容，不会"钱花了、字没了"。

**已知瑕疵**：断连时 `finish_reason` 仍是 `stop`，无法从审计上区分"正常结束"和"用户中途关掉"。
一行可修——在 `!completed && session.isClosed()` 分支里置为 `client_closed`，待办。

---

## 四、这次抓包的关键数字

| 时刻 | 事件 | 说明 |
|---|---|---|
| **13ms** | HTTP 200 | Java 建好 SSE 并返回，Tomcat 线程已释放 |
| 14ms | `meta` | 会话与消息 ID 就绪（messageId=27） |
| 40ms | `intent=DIET` | 分类置信度 0.95 |
| 52 / 57ms | `citation` ×2 | kb-001（GI/饮食，得分 1.00）、kb-004（低血糖，0.797） |
| 52→2053ms | *规划超时* | LLM 规划 2s 未返回 → `agent.tool_plan_llm_timeout` → **回落规则规划器**（3 个工具） |
| 2053ms | `tool` ×3 | profile / 7 天汇总 / 最近 10 条，三次 `/internal/v1/tools/**` 均 200 |
| **3304ms** | 首个 `delta` | 首字延迟，主要是规划超时 2s + 模型首 token |
| **4738ms** | `done` | 共 234 个事件（226 条 delta）；promptTokens 3754 / completionTokens 225 |

> 注意这段真实数据里 **规划超时占了 2s**。这就是为什么规划要设 2s 上限：
> 超时回落规则，最坏情况多花 2s，而不是无限等。语义缓存命中时则完全跳过规划，22ms 返回。

---

## 五、想复现

```powershell
# 1. 起服务
powershell -ExecutionPolicy Bypass -File scripts/start-all.ps1

# 2. 抓一次事件序列
node scripts/trace-request.mjs "我最近空腹 7.8，早餐怎么吃"

# 3. 看审计落库
#    运营端 → AI 会话审计 → 最新会话，能看到意图、引用、工具链、耗时、token
```
