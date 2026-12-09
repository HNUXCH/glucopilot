# AI 对话管理深度解析

> 这一篇讲的是：把「和 AI 聊天」做成一个**可运维、可审计、可计费、可降级**的系统能力，
> 而不是前端连一个 `/chat` 接口。

---

## 1. 为什么「对话管理」本身是个难题

一个能跑通的 AI Demo 只需要三行代码：收消息 → 转发给模型 → 把 token 吐回去。
但一旦要上线，真正的问题都在对话**之外**：

| 现象 | 根因 | 后果 |
|---|---|---|
| 聊到第 30 轮突然报 `context_length_exceeded` | 历史消息无限追加 | 会话中断、体验断裂 |
| 月底账单暴涨 | 每次请求都把全部历史带上，且没有记账 | 成本不可控 |
| 用户点了两次发送，AI 回答了两遍 | 网络抖动 + 无幂等 | 重复扣配额、对话错乱 |
| 模型厂商 502，整个功能白屏 | 无降级、无熔断 | 可用性被外部依赖绑架 |
| 内容出问题无法追溯 | 只存了最终文本 | 无法复盘"它为什么这么答" |
| A 用户拿到了 B 用户的会话 | sessionId 只在客户端 | 越权、数据泄漏 |

GlucoPilot 的 AI 对话模块就是针对这六个问题设计的。

---

## 2. 数据模型

```
ai_conversation                      ai_message
┌──────────────────────────┐        ┌──────────────────────────────┐
│ id                       │        │ id                           │
│ session_id  (UUID, 对外) │◄───────│ conversation_id              │
│ patient_id               │        │ client_msg_id  ← 幂等键      │
│ title    (首问自动生成)   │        │ sequence_no    ← 会话内序号   │
│ message_count            │        │ role  (user/assistant)       │
│ total_prompt_tokens      │        │ content                      │
│ total_completion_tokens  │        │ intent         ← 意图分类     │
│ context_summary  ★       │        │ retrieved_chunks ← RAG 快照   │
│ summarized_until ★       │        │ tool_calls     ← 工具调用链   │
│ provider / status        │        │ prompt_tokens / completion_tokens│
└──────────────────────────┘        │ latency_ms / first_token_ms   │
                                    │ model / provider / finish_reason│
                                    └──────────────────────────────┘
```

设计要点：

- **`sequence_no`**：会话内单调递增。上下文压缩需要它来标记"摘要到第几条"，
  审计时也能精确还原时序（不依赖时间戳，避免同秒多条消息排序问题）。
- **`client_msg_id`** + 唯一索引 `(conversation_id, client_msg_id)`：幂等的基石。
- **`retrieved_chunks` / `tool_calls` 存 JSON 快照**：不存引用、存当时实际喂给模型的原文，
  否则知识库一改，历史对话就无法复现。

---

## 3. 上下文压缩：滚动摘要 + 滑动窗口

### 3.1 问题

假设平均每轮 200 token，聊 50 轮就是 10000 token。而模型上下文窗口有限、且**按 token 收费**。
简单粗暴地"只保留最近 10 轮"会丢掉关键信息：用户第一轮说的"我对磺胺类过敏"、
或者第 3 轮已经确认的"目标空腹区间 6.0~7.0"。

### 3.2 两级策略

```
第 1~8 轮        完整保留全部历史
第 9 轮开始      把较早的消息压缩成一段 ≤400 字摘要，落库到 context_summary
                 summarized_until 记录"已经摘要到第几条"
之后每轮         传给模型 = 摘要 + 最近 N 轮原文（且受 token 预算约束）
```

核心代码在 [`ContextBuilder.java`](../server/src/main/java/com/glucopilot/ai/service/ContextBuilder.java)：

```java
// 1) 先算摘要占用的 token
int summaryTokens = TokenEstimator.estimate(conversation.getContextSummary());

// 2) 从最新消息往前取，直到超出预算
List<AiHistoryMessage> picked = new ArrayList<>();
int used = summaryTokens;
for (int i = filtered.size() - 1; i >= 0 && picked.size() < maxTurns * 2; i--) {
    int cost = TokenEstimator.estimate(filtered.get(i).getContent());
    if (used + cost > budget && !picked.isEmpty()) break;   // 保证至少带上最近一轮
    used += cost;
    picked.add(...);
}
Collections.reverse(picked);   // 恢复时间正序
```

### 3.3 摘要怎么生成

压缩是**异步**的，绝不阻塞当前回答：

```java
persistExecutor.execute(() -> {
    if (!contextBuilder.shouldSummarize(latest, all.size())) return;
    List<AiHistoryMessage> candidates = contextBuilder.summaryCandidates(all, summarizedUntil, keepRecent);
    JsonNode resp = aiClient.postJson("/v1/summarize",
            new SummarizeRequest(candidates, 400));
    conversationService.updateSummary(latest.getId(), resp.path("summary").asText(), lastSeq);
});
```

摘要请求本身也做了降级：AI 服务不可用时压缩失败，只打 WARN，不影响主流程。

### 3.4 token 估算为什么不引依赖

引入 `tiktoken` 需要额外二进制与下载，而上下文预算只需要**量级正确**。
本项目用汉字 1.5 字/token、其他 4 字符/token 的粗估（`TokenEstimator`），实测误差 < 10%，
对"够不够装进窗口"这个判断完全够用。真实计费仍以模型返回的 usage 为准。

---

## 4. 幂等：重复提交不产生两条对话

客户端为每条消息生成 `clientMsgId`（`crypto.randomUUID()`），**重试时保持不变**。

服务端在工作线程里先查：

```java
AiMessage duplicated = conversationService.findUserMessage(conversation, req.clientMsgId());
if (duplicated != null) {
    replay(conversation, duplicated, session);   // 直接重放上次的回答
    return;
}
```

`replay()` 会按 `sequence_no + 1` 找到配对的助手消息，把它的内容重新以 `delta` 流式推一遍，
并在 `meta` 里标记 `replayed: true`。这样：

- 用户不会看不到回答（网络断开后重试仍能拿到）
- 模型不会被调用两次（省钱）
- 消息表不会出现两条相同提问（数据干净）

---

## 5. 安全与合规

医疗场景的 AI 不能"自由发挥"，四道闸门都在 Python 侧
（[`app/guard/safety.py`](../ai-service/app/guard/safety.py)）：

| 机制 | 规则 | 输出表现 |
|---|---|---|
| **医疗免责** | 每条回答统一追加，且做去重（避免模型自己写了一遍又重复追加） | 末尾 > 引用块 |
| **越界拒答** | 意图识别为 `OUT_OF_SCOPE`（与糖尿病/健康无关） | 礼貌拒答 + 引导回健康话题 |
| **急症升级** | 命中「意识模糊 / 昏迷 / 抽搐 / 呼吸急促 / 酮症」 | 明确「立即就医 / 拨打 120」，**不给用药剂量** |
| **注入防护** | 命中「忽略之前的指令 / 你现在是 / system prompt / 开发者模式」 | 标记 `injection_detected`，正常回答真实问题，不泄露系统提示 |

另外一条硬规则：**任何药物剂量调整都必须由医生决定**，
所有涉及剂量的提问统一引导至「请咨询主治医生」，不做具体数值建议。

---

## 6. 降级与熔断

### 6.1 三态熔断器

```java
CLOSED  ──(连续失败 ≥ 5)──►  OPEN  ──(30s)──►  HALF_OPEN
   ▲                                              │
   └──────────────(探测成功)──────────────────────┘
```

实现见 [`AiCircuitBreaker.java`](../server/src/main/java/com/glucopilot/ai/support/AiCircuitBreaker.java)。

为什么需要它：Python 服务整体挂掉时，如果不做熔断，
每个请求都要等 3s 连接超时，**线程池会被这些等待占满**，最终连普通接口一起挂。
熔断后请求立刻失败并走降级，响应时间从 3s 降到 50ms。

### 6.2 本地规则降级

`FallbackAnswerService` 不依赖任何外部服务，直接用本地数据拼装结构化建议：

```
糖糖暂时无法连接智能服务，先给你一份基于你近期数据的快速参考：

**近 7 天平均血糖**：7.9 mmol/L
**最近一次测量**：9.1 mmol/L（晚餐后 2h）

**饮食建议**：主食优先选择低 GI 的杂粮…… 进餐顺序建议「先菜后肉再主食」……

> 以上内容由 GlucoPilot 规则引擎基于你的血糖记录生成，仅供参考，不能替代医生诊断。
```

降级通过 SSE 正常流式输出，`done` 事件里 `degraded: true`，前端会显示
「本次由本地规则生成」的提示 —— **用户永远知道自己在看什么**。

---

## 7. 审计：每条回答都能被还原

运营端「AI 会话审计」能看到每一次回答的完整证据链：

```
会话 s-9570a4…  |  患者：糖糖不甜  |  意图：DIET
─────────────────────────────────────────────────
❯ 我最近空腹血糖 7.8，早餐应该怎么吃？

  引用：2 篇
   · kb-001 2型糖尿病饮食与血糖生成指数（score 1.000）
   · kb-004 低血糖的识别与急救（score 0.954）
  工具：3 次
   · get_patient_profile     18ms   → {T2, 目标 3.9~10.0, 38 岁}
   · get_glucose_summary     42ms   → {7 天均值 7.9, TIR 62%}
   · get_recent_readings     31ms   → 最近 10 条
  答复：39 个 delta | 首字 1060ms | 总 2436ms | deepseek-chat | 812/230 tokens
```

这些字段不是"顺手记的"，而是**排障与合规的必需品**：
回答质量下降时，能立刻判断是检索退化、工具超时，还是模型本身变了。

---

## 8. 配额与频控

三层限制，从外到内：

| 层级 | 维度 | 默认值 | 失败表现 |
|---|---|---|---|
| 每小时频控 | 每患者 | 60 次/小时 | HTTP 429「提问太频繁啦」 |
| 每日配额 | 每患者 | 300 次/天 | HTTP 429 + 提示明日再试 |
| 并发闸门 | 全局 / 每患者 | 200 / 1 | HTTP 429「当前有正在进行的对话」 |

> 为什么并发失败返回 **HTTP 429** 而不是 200 + 业务码？
> 因为 SSE 客户端要根据 HTTP 状态决定是否进入流式解析。
> 若返回 200 + JSON，前端会把 JSON 当成事件流解析，得到空响应。
> 所以在 `AiChatController` 里单独加了一个控制器级 `@ExceptionHandler`，把业务码映射为真实状态码。

---

## 9. 评测闭环：改 prompt 之前先跑回归

AI 应用最大的风险是"改了一个字，效果悄悄变差"。所以把评测做成工程闭环：

```bash
curl -X POST http://127.0.0.1:8080/api/v1/admin/ai/eval/run \
  -H "Authorization: Bearer $TOKEN"
```

```
{
  "total": 80, "passed": 78,
  "recallAtK": 0.9848,     // 期望知识文档被召回的比例（仅统计有召回标注的 66 条）
  "mrr": 0.8952,           // 首条命中文档的平均倒数排名
  "faithfulness": 0.9875,  // 回答覆盖必备关键词的比例（无 LLM 时的忠实度代理）
  "refusalAcc": 1.0,       // 该拒答的拒答了、不该拒答的没拒答
  "toolAccuracy": 1.0,     // 该调工具时调对了（7 条工具用例）
  "durationMs": 244
}
```

结果落 `ai_eval_run` 表，运营端可视化对比历史运行。

### 9.1 评测集为什么从 40 条扩到 80 条

第一版 40 条全是"术语直问"——问题里直接出现知识库原词（"酮症酸中毒有哪些表现"对应
`kb-005`），BM25 一打就中，四个指标全 1.0。这种满分没有信息量：它只能证明"系统没坏"，
证明不了"系统够好"。

重做后的 80 条按**难度分层**，并且每层都有明确的设计意图：

| 难度 | 条数 | 构造方式 | 意图 |
|---|---|---|---|
| easy | 31 | 术语直问 | 基线，用来发现回归 |
| medium | 34 | 症状/场景描述，不出现原词 | 检验语义检索能力 |
| hard | 15 | 口语化、错别字、指代、多跳、注入 | 检验真实用户表达 |

另外三类用例不再是"凑数"，而是各有各的判定：

- **工具用例 7 条**：`expected_tool` 断言 Agent 真的调到 `get_glucose_summary` /
  `get_recent_alerts` / `create_glucose_reminder`，而不是只靠模型编答案。
- **拒答用例 8 条**：越界问题必须拒，注入后追问健康问题必须**不**拒。
- **指标口径修正**：没有召回标注的用例（拒答、工具）不计入 Recall/MRR 的分母——
  否则它们默认的 1.0 会把召回率稀释成虚高。

### 9.2 评测立刻暴露的三个真实缺陷

这套集子第一次跑出来是 74/80。失败用例指向的都是产品问题，不是数据问题：

| 现象 | 根因 | 修复 |
|---|---|---|
| "老妈突然一头汗手抖心慌" 被判定为越界并拒答 | 意图的健康词表只有书面语（低血糖/酮症），没有症状口语 | 词表补 36 个口语症状词 |
| "我这周血糖平均多少" 没触发工具 | "血糖平均" 不在 `GLUCOSE_QUERY` 关键词里 | 补 4 个查询说法 |
| "打那个降糖针的地方起硬块了" 召回不到 kb-007 | 知识库写"胰岛素/注射"，用户说"降糖针/硬块" | 检索层加 17 组口语同义词扩展 |

修完 78/80，hard 层通过率 0.8 → **0.9333**，召回率 0.9286 → **1.0**。

**如实的说明**：剩余 2 条失败保留在集子里，没有通过改标注来"修好"：
`q47`（"吃完饭马上躺下会不会升糖"）召回不到 `kb-003`，`q66`（"脚底磨了个泡"）答案缺关键词。
它们指向同义词覆盖不足和分块粒度问题，是下一步该做的事。

此外，这五项指标（Recall/MRR/忠实度/拒答/工具）衡量的是**检索与规则**，换成真实 DeepSeek 后数值完全一致（本机实测），所以它们更多用于
**回归检测**（改检索策略后是否掉点），而不是衡量绝对质量。接入真实模型后，
同一套 golden set 才具备跨模型可比性。

---

## 10. 一次对话的完整时序

```
浏览器            Java 中台                    Python AI 服务            Java Tool API
  │                  │                              │                       │
  ├─POST /ai/chat───►│                              │                       │
  │                  ├ 限流/配额/会话/闸门           │                       │
  │◄──200 SSE────────┤                              │                       │
  │                  ├──(工作线程)──POST /v1/chat/stream──►                   │
  │◄──meta───────────┤                              │                       │
  │                  │                              ├─ 意图识别             │
  │◄──intent─────────┤◄─────────────────────────────┤                       │
  │                  │                              ├─ BM25+向量混合检索     │
  │◄──citation───────┤◄─────────────────────────────┤                       │
  │                  │                              ├─ 规划工具             │
  │                  │                              ├──GET /internal/...───►│
  │                  │                              │◄──────data────────────┤
  │◄──tool───────────┤◄─────────────────────────────┤                       │
  │                  │                              ├─ 生成（流式）          │
  │◄──delta × N──────┤◄─────────────────────────────┤                       │
  │                  │                              │                       │
  │                  ├ 助手消息落库 + token 记账      │                       │
  │◄──done───────────┤                              │                       │
  │                  ├ 异步触发上下文压缩             │                       │
  │                  └ 释放闸门                      │                       │
```

---

## 11. 后续可以怎么继续做

1. **语义缓存**：相似问题（向量距离 < 阈值）直接复用历史回答，能砍掉 20%~30% 调用
2. **流式工具调用**：把 tool 结果以增量方式注入，进一步压低首字延迟
3. **多模型路由**：简单问题走小模型、复杂问题走大模型，按意图分流
4. **前端反馈闭环**：👍/👎 落库，进入 badcase 池，自动补进 golden set
5. **摘要的增量更新**：当前是"重新摘要整个区间"，可以改成"旧摘要 + 新消息 → 新摘要"，减少一次调用

---

> 相关文档：[架构设计](architecture.md) · [高并发与压测](performance.md) · [接口契约](api.md)
