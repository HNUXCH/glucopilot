# 高并发设计与压测报告

> 这篇讲两件事：**为什么 AI 流式接口的并发模型和普通 REST 完全不同**，
> 以及**用压测把问题打出来、改掉、再验证**的完整过程。

---

## 1. 并发模型：SSE 不能在 Tomcat 线程上读

### 1.1 问题本质

普通 REST 接口的耗时是毫秒级：`请求 → 查库 → 返回`，线程占用极短。
而 AI 流式回答的耗时是**秒级**（本项目 mock provider 下 0.5~5s，真实大模型常见 3~20s）。

如果直接在 Controller 里读下游流并转发：

```
200 个并发 SSE 连接  →  200 个 Tomcat 请求线程被长时间占用
                    →  Tomcat 默认 maxThreads=200 被吃满
                    →  连 /actuator/health 都进不来
```

这是把「长连接」当「短请求」处理的典型后果。

### 1.2 解法：请求线程立即释放，业务在专用线程池完成

```java
@PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public ResponseEntity<SseEmitter> chat(@Valid @RequestBody ChatReq req) {
    SseEmitter emitter = aiChatService.chat(patientId, req);   // 内部提交到线程池
    return ResponseEntity.ok()
            .header("X-Accel-Buffering", "no")                  // 关掉 Nginx 缓冲
            .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform")
            .body(emitter);
}
```

Servlet 3 的异步模型（`SseEmitter`）让容器线程在返回 `emitter` 后**立刻归还线程池**，
真正的读流、转发、落库发生在 `aiStreamExecutor` 里。

```
耗时分布（压测实测，64 并发）
┌──────────────────────────────────────────────────────────────┐
│ Tomcat 线程占用  │███ 约 1~3ms（建会话 + 抢闸门 + 返回 emitter）│
│ 工作线程占用     │████████████████████████ 300~6000ms（读流转发）│
└──────────────────────────────────────────────────────────────┘
```

### 1.3 线程池参数不是拍脑袋的

```java
new ThreadPoolExecutor(
    32, 256,                    // core / max
    60, TimeUnit.SECONDS,
    new ArrayBlockingQueue<>(32),  // ← 关键：小队列
    threadFactory,
    new ThreadPoolExecutor.AbortPolicy());  // 满了直接拒，不堆积
```

**为什么队列这么小**：`ThreadPoolExecutor` 的调度规则是「核心线程满了先排队，
队列满了才扩到 max」。如果队列开 1000，200 并发会变成"32 个线程干活 + 168 个排队"，
首字延迟从 300ms 恶化到 5s+，而线程数永远上不去。

小队列（32）迫使线程池快速扩到 max=256，配合前置信号量（全局 200）做到：
**要么立刻开始干，要么立刻失败**，绝不排队。

---

## 2. 三级流量控制

```
                  ┌─────────────────────────────────────────┐
  请求 ──────────►│ 1. 每小时频控  60 次/患者/小时            │  超限 → 429
                  ├─────────────────────────────────────────┤
                  │ 2. 每日配额    300 次/患者/天             │  超限 → 429
                  ├─────────────────────────────────────────┤
                  │ 3. 并发闸门    全局 200 + 每患者互斥 1     │  超限 → 429
                  └─────────────────────────────────────────┘
```

### 2.1 并发闸门（`StreamGuard`）

```java
Integer current = userHolds.merge(patientId, 1, Integer::sum);
if (current > perUserLimit) { userHolds.merge(patientId, -1, Integer::sum); return false; }
if (!globalPermits.tryAcquire()) { userHolds.merge(patientId, -1, Integer::sum); return false; }
activeStreams.incrementAndGet();
return true;
```

- **全局信号量**：保护自己不被突发流量打爆，也保护下游模型服务
- **每用户互斥**：同一个用户开两条流没有任何业务意义，只会被脚本刷
- **失败即拒**：返回 429 而不是排队 —— 排队会让首字延迟不可控，交互式场景体验更差

### 2.2 为什么业务错误要用 HTTP 429

这是压测时踩到的坑（见 §5.2）：

SSE 客户端（浏览器 `fetch`）要根据 **HTTP 状态码**决定是否进入流式解析。
如果闸门拒绝时返回 `HTTP 200 + {"code":42900}`，前端会把这段 JSON 当成事件流去解析，
拿到空响应，然后显示一个"AI 没有回复"的诡异状态。

所以在 `AiChatController` 里加了一个**控制器级** `@ExceptionHandler`，
只对这一个接口把业务码映射为真实状态（429/401/403/409/400），
其余 REST 接口仍保持统一的 `200 + code` 约定，不影响前端拦截器。

---

## 3. 缓存与击穿防护

| 场景 | 策略 |
|---|---|
| 患者档案（每条 AI 请求都要读） | Caffeine 本地缓存，TTL 120s |
| 看板聚合（多表 JOIN，秒级） | `@Cacheable` + 手动 `POST /admin/dashboard/refresh` |
| 积分余额 | `@CacheEvict` 在扣减后失效 |
| 热点知识库 | Python 侧启动时全量载入内存（46 chunks），零 IO |

配置层面：`spring.cache.type=caffeine`（开发） / `redis`（生产 profile）。
业务代码只依赖 Spring Cache 抽象，**换实现不改一行代码**。

---

## 4. 数据库层

### 4.1 索引设计

建表脚本（`db/schema.sql`）只负责表结构与唯一约束；二级索引单独放在
`db/mysql-indexes.sql`，按真实查询路径逐条对应：

| 表 | 索引 | 支撑的查询 |
|---|---|---|
| `glucose_reading` | `(patient_id, deleted, measured_at)` | 患者某时间段的记录 / 统计 / 趋势 |
| `glucose_reading` | `(deleted, measured_at)` | 运营看板的全平台聚合（按天、按小时） |
| `ai_message` | `(conversation_id, sequence_no)` | 会话回放，且 `ORDER BY sequence_no` 可走索引，无需 filesort |
| `ai_message` | `(role, created_at)` | 运营统计：意图分布、provider 分布、日活提问数 |
| `ai_conversation` | `(patient_id, deleted, last_message_at)` | 患者会话列表，按最近活跃倒序 |
| `post` | `(status, deleted, created_at)` | 社区信息流 + 运营审核列表，两者共用 |
| `post` | `(status, deleted, hot_score)` | 热门排序 |
| `points_record` | `(biz_id)` | 幂等校验：同一业务事件不重复加分 |
| `exchange_order` | `UNIQUE (order_no)` | 单号唯一（原 schema 漏了唯一约束） |
| `health_alert` | `(patient_id, created_at)` / `(status, created_at)` | 患者预警列表 / 运营待处理 |
| `audit_log` | `(created_at)` / `(actor_id, created_at)` | 审计翻页 / 按操作人追溯 |

三条设计原则：

1. **把排序列放进索引尾部**，让 `ORDER BY ... DESC` 直接走索引顺序，避免 `Using filesort`。
   这就是 `(conversation_id, sequence_no)`、`(status, deleted, created_at)` 的由来。
2. **软删除列参与复合索引**。所有查询都带 `deleted = 0`，把它放在等值列那一侧而不是尾部，
   才能继续利用后面的范围列。
3. **平台级聚合单独建索引**。患者维度查询都有 `patient_id` 前缀，但看板的 `WHERE deleted=0
   AND measured_at >= ?` 用不上它，必须再有一条以 `deleted` 开头的索引，否则就是全表扫。

> H2 演示库只有约 4700 行，索引收益测不出来，所以这组索引只在 MySQL 上执行：
> `mysql -u root -p glucopilot < server/src/main/resources/db/mysql-indexes.sql`

### 4.2 其他约定

- **避免 N+1**：社区列表一次性 `IN` 查作者 + 一次性 `IN` 查当前用户点赞集合
- **批量写**：演示数据初始化用多值 `INSERT`（4700 条从 4700 次往返降到 24 次）
- **原子操作优先**：
  - 计数：`UPDATE ... SET like_count = like_count + 1`（不做读-改-写）
  - 库存：`UPDATE ... WHERE stock >= n`（杜绝超卖）
  - 积分：`SELECT ... FOR UPDATE` + 条件 UPDATE（杜绝负余额）
- **分页硬上限**：`size` 最大 100，防止 `size=100000` 拖垮数据库

---

## 5. 压测：怎么把问题打出来

工具：[`scripts/loadtest.mjs`](../scripts/loadtest.mjs)（零依赖 Node 脚本，
两个场景：`api` 混合读、`ai` 流式并发，输出 p50/p95/p99 与错误分布）。

环境：Windows / JDK 17 / H2 文件库 / Node 24 / 单机 8 核 / Python 单进程 uvicorn。

### 5.1 结果

**REST 混合读（7 个接口轮询）**

```bash
node scripts/loadtest.mjs --scenario api --concurrency 32 --requests 640
```

| 指标 | 值 |
|---|---|
| 成功率 | **100%**（640/640） |
| 吞吐 | **789 QPS** |
| P50 / P95 / P99 | **30 / 84 / 115 ms** |
| 最大 | 139 ms |

**AI 流式（16 用户并发）**

| 指标 | 值 |
|---|---|
| 成功率 | 100%（64/64） |
| 首字 P50 / P95 | 149 / 213 ms |
| 总耗时 P50 / P95 | 378 / 464 ms |

**AI 流式（64 用户并发，128 请求）**

| 指标 | 值 |
|---|---|
| 成功率 | **100%**（128/128） |
| 首字 P50 / P95 / P99 | 2365 / 3409 / 3542 ms |
| 总耗时 P50 / P95 / P99 | 4535 / 6222 / 6504 ms |
| **峰值活跃流** | **64**（`ai_stream_active` 逐秒采样：`0→64→…→64→32→21→0`） |
| 闸门拒绝 | 0 |
| 5xx | 0 |

> 峰值活跃流精确等于并发数、结束后完整回落到 0 —— 说明闸门没有泄漏许可，
> 线程池没有任务堆积。**Java 侧不是瓶颈**。

**瓶颈定位**：64 并发下首字 2.3s、总耗时 4.5s，而 16 并发下只有 0.15s/0.4s。
线性恶化说明 Python 侧（单进程 uvicorn + CPU 密集型向量检索/生成）是串行瓶颈，
而 Java 网关在 64 并发下依然零拒绝、零错误。

### 5.2 单用户互斥的验证

```bash
node scripts/loadtest.mjs --scenario ai --users 1 --concurrency 10 --requests 20
```

```
13 × HTTP 429 {"code":42900,"message":"当前有正在进行的对话，请等待回复完成后再提问"}
```

设计生效：同一个患者并发开流被正确拦截，并且拿到**可展示的中文提示**而不是裸状态码。

---

## 6. 踩坑复盘（三个真实缺陷）

### 6.1 `VALUE` 是 H2 的保留字

MyBatis-Plus 在为「列名 ≠ 属性名」的字段生成投影时会自动追加别名：`glucose_value AS value`。
MySQL 8 里 `VALUE` 是非保留字，能跑；H2 2.x 里它是保留字，直接语法错误。

**修复**：列名改为 `glucose_value` / `alert_value`，并在 H2 URL 加 `NON_KEYWORDS=VALUE`；
统计类查询改用显式投影（`SELECT glucose_value ...`）而不是 `LambdaQueryWrapper.select(...)`。

> 教训：跨数据库方言开发时，别用非标准保留字做列名。`value` / `key` / `level` / `day` 都是坑。

### 6.2 Spring Security 会让 SSE 连接"莫名其妙断掉" ★

**现象**：单用户请求 100% 成功，但 8 个并发用户时大量请求报 `HTTP 200 terminated` ——
连接建立后立即被掐断，客户端一个事件都收不到。

**日志**：

```
Servlet.service() threw exception [Unable to handle the Spring Security Exception
because the response is already committed.] with root cause
org.springframework.security.access.AccessDeniedException: Access Denied
    at AuthorizationFilter.doFilter(AuthorizationFilter.java:98)
```

**根因**：`SseEmitter` 完成时会触发 Servlet 容器的 **ASYNC 派发**，
这个派发会**重新走一遍 Security 过滤器链**。但此时：
- `JwtAuthFilter` 继承 `OncePerRequestFilter`，默认**跳过**异步派发
- `SecurityContextHolder` 又是 `ThreadLocal`，原线程清理后新线程里为空

于是 `AuthorizationFilter` 认为"未认证"，抛 `AccessDeniedException`；
而响应已经提交（SSE 头已发出），Spring 无法再写 401，最终 Tomcat 直接断开连接。

**修复**：

```java
.authorizeHttpRequests(auth -> auth
    .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR, DispatcherType.FORWARD)
        .permitAll()
    ...)
```

**为什么安全**：`DispatcherType` 由容器设置，外部请求无法伪造；
这几个派发类型只可能来自服务端内部（异步完成、错误页、forward）。

**修复后**：8 并发 → 16 并发 → 64 并发，成功率从 0% 变成 100%。

> 这是本次重制最有价值的一次排查：**它只在并发 + 异步 + 安全框架三者叠加时出现**，
> 单测和手工点点点都发现不了。

### 6.3 统一响应体与 SSE 的冲突

见 §2.2。业务错误返回 `200 + code` 对 REST 友好，对 SSE 是灾难。

**修复**：控制器级异常处理，把闸门/配额类错误映射为真实 HTTP 状态。

---

## 7. 还没做但值得做

| 方向 | 说明 |
|---|---|
| **Redis 分布式限流** | 当前 `StreamGuard` 是单机信号量；多实例部署需换 Redisson `RSemaphore` / Redis + Lua 滑动窗口 |
| **语义缓存** | 相似问题命中缓存，预计可省 20%~30% 模型调用 |
| **响应压缩** | SSE 不适合 gzip（会破坏流式），但可以缩短 delta 粒度 |
| **全链路追踪** | 已透传 `X-Trace-Id`，接入 SkyWalking 即可看 Java→Python→Java 的完整链路 |
| **模型侧流控** | 按 provider 维度做并发配额，避免单一模型打满影响全站 |
| **共享检索索引** | 多 worker 各持一份索引，46 chunk 尚可忽略；库变大后可抽成独立检索服务 |

---

## 8. AI 服务的吞吐上限与多进程扩展

### 8.1 先定位瓶颈在哪一层

压测时容易把 Java 层的问题误判成 Python 层的。用两个数字就能区分：

| 观测 | 数值 | 结论 |
|---|---|---|
| 单请求处理耗时（进程内直调 `/v1/chat/stream`） | **19.3 ms** | 服务本身不慢 |
| 单进程 QPS 上限（16 并发） | 102 | 与 19.3 ms 对得上：`1000/19.3 ≈ 52` × 异步并发因子 |
| 单进程 QPS（64 并发） | **97.9**（几乎不涨） | 并发翻 4 倍，吞吐纹丝不动 → **CPU 打满** |
| 64 并发下 TTFT p95 | 673 ms（16 并发时 198 ms） | 请求在队列里排队，延迟线性放大 |

**判据**：如果 QPS 随并发上升而饱和，同时延迟随并发线性上升，就是 CPU 密集；
如果 QPS 也不涨、延迟也不涨，那才是上游限流。

实测确认瓶颈在 Python 进程本身：单进程约 100 QPS，`retriever.search` 仅 0.82 ms，
mock provider 生成 0.01 ms，剩下的 19 ms 花在 prompt 拼装、安全校验、引用组装与
SSE 序列化上 —— 全是纯 CPU，受 GIL 限制无法靠线程摊开。

### 8.2 用多进程摊开

`uvicorn --workers N` 起 N 个独立进程，每个进程各自持有一份知识库索引与预测模型
（当前 46 个 chunk + 一个 GBDT 模型，约 200 MB/进程）。

压测结果（同一台机器，mock provider，绕开 Java 层直压 Python）：

| 进程数 | 并发 | QPS | TTFT p50 | TTFT p95 |
|---|---|---|---|---|
| 1 | 16 | 102 | 152 ms | 198 ms |
| 1 | 64 | 98 | 651 ms | 673 ms |
| **4** | 16 | **253** | 56 ms | **123 ms** |
| **4** | 64 | **292** | 208 ms | **308 ms** |

- 吞吐 **2.6~3.0×**（4 进程未线性到 4×：压测客户端与服务在同一台机器上抢 CPU）
- 64 并发下的 P95 首包延迟 **673 → 308 ms（-54%）**

启动方式已内置到 `scripts/start-all.ps1`：

```powershell
scripts/start-all.ps1              # 默认 2 个 worker
scripts/start-all.ps1 -AiWorkers 4 # 内存充足时开 4 个
```

> 有状态的东西都放在 Java 侧（会话、消息、限流），Python 侧只有启动时构建的只读索引，
> 所以多进程之间不需要共享状态 —— 这是能直接加 worker 的前提。

---

> 相关文档：[AI 对话管理](ai-conversation.md) · [架构设计](architecture.md) · [接口契约](api.md)
