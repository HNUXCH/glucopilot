# GlucoPilot API 契约 v2

> 所有接口前缀 `/api/v1`，JSON UTF-8。除登录与 SSE 外均需 `Authorization: Bearer <jwt>`。
> 统一响应体：`{ "code": 0, "message": "ok", "data": ..., "traceId": "..." }`
> 业务错误 `code != 0`；HTTP 状态码仍为 200/4xx/5xx（4xx 时同样返回统一结构）。

## 0. 通用约定

| 项 | 说明 |
|---|---|
| 分页入参 | `page`（从 1 开始）、`size`（默认 10，最大 100） |
| 分页出参 | `{ "records": [], "total": 0, "page": 1, "size": 10, "pages": 0 }` |
| 时间格式 | ISO-8601，`2025-03-01T08:30:00`（无时区，服务端按 Asia/Shanghai 处理） |
| 血糖单位 | mmol/L，保留 1 位小数 |
| Token 域 | `PATIENT` 与 `ADMIN` 两套 token，互不通用 |

### 错误码

| code | 含义 |
|---|---|
| 0 | 成功 |
| 40100 | 未登录 / token 失效 |
| 40300 | 无权限 |
| 40001 | 参数校验失败 |
| 40004 | 资源不存在 |
| 40900 | 业务冲突（重复绑定、库存不足等） |
| 42900 | 触发限流 |
| 50000 | 服务内部错误 |

---

## 1. 认证

### POST `/auth/admin/login`
```json
{ "username": "admin", "password": "admin123" }
```
→ `{ "token": "...", "expiresIn": 7200, "admin": { "id":1, "username":"admin", "realName":"超级管理员", "role":"SUPER_ADMIN" } }`

### POST `/auth/patient/login`
演示环境免小程序 code：直接传 `openId`（不存在则自动注册）。
```json
{ "openId": "demo-patient-1" }
```
→ `{ "token": "...", "expiresIn": 7200, "patient": { ...PatientProfile } }`

### GET `/auth/me`
→ `{ "principalType": "PATIENT|ADMIN", "id": 1, "name": "...", "role": "...", "extra": {} }`

---

## 2. 患者端 — 个人与设备

### GET `/patient/profile`
→
```json
{ "id":1, "nickname":"糖糖", "avatar":null, "gender":2, "birthYear":1990,
  "heightCm":170.0, "weightKg":65.0, "diabetesType":"T2", "diagnosedAt":"2020-05-01",
  "targetLow":3.9, "targetHigh":10.0, "pointsBalance":320, "city":"杭州" }
```

### PUT `/patient/profile`
同上字段子集：`nickname, gender, birthYear, heightCm, weightKg, diabetesType, targetLow, targetHigh, city`

### GET `/patient/device`
→ `{ "bound": true, "device": { "id":1,"sn":"GP-2024-0001","model":"GP-A1","battery":86,"status":"ONLINE","lastHeartbeatAt":"..." } }`；未绑定返回 `{"bound": false, "device": null}`

### POST `/patient/device/bind` `{ "sn": "GP-2024-0001" }`
### DELETE `/patient/device`

---

## 3. 患者端 — 血糖

### GET `/glucose/readings?from=&to=&period=&page=&size=`
`period` ∈ `FASTING|BREAKFAST_2H|LUNCH_2H|DINNER_2H|BEDTIME|NIGHT|RANDOM`
→ 分页，`records: [{ "id":1, "value":6.4, "measuredAt":"...", "period":"FASTING", "level":"IN_RANGE", "source":"DEVICE", "note":null }]`

`level` ∈ `LOW | IN_RANGE | HIGH | VERY_HIGH`

### POST `/glucose/readings` `{ "value":6.4, "measuredAt":"...", "period":"FASTING", "note":"..." }`
### DELETE `/glucose/readings/{id}`

### GET `/glucose/summary?days=7|14|30|90`
```json
{ "days":7, "count":28, "avg":7.2, "fastingAvg":6.1, "postprandialAvg":8.9,
  "max":13.2, "min":3.4, "sd":1.9, "cv":0.26,
  "tir":0.71, "tbr":0.04, "tar":0.25,
  "gmi":6.8, "score":78, "scoreLevel":"GOOD" }
```
`tir/tbr/tar` 为 0~1 小数；`score` 0~100 综合评分；`scoreLevel` ∈ `EXCELLENT|GOOD|FAIR|POOR`

### GET `/glucose/trend?days=30`
→ `[{ "date":"2025-03-01", "avg":7.1, "fasting":6.0, "postprandial":8.8, "min":4.2, "max":11.0, "count":4 }]`

### GET `/glucose/hourly-distribution?days=30`
→ `[{ "hour":8, "avg":6.4, "count":22, "highRate":0.12 }]` 24 条

### GET `/glucose/period-distribution?days=30`
→ `[{ "period":"FASTING", "avg":6.2, "count":30, "inRangeRate":0.83 }]`

### GET `/glucose/report?type=WEEK|MONTH`
→
```json
{ "type":"WEEK", "start":"2025-03-01", "end":"2025-03-07",
  "summary": { ...同上 summary 结构... },
  "highlights": ["空腹血糖较上周下降 0.6 mmol/L"],
  "risks": ["夜间 2 次低血糖风险"],
  "suggestions": ["睡前加餐可增加 100ml 无糖酸奶"],
  "generatedBy": "RULE|LLM" }
```

### POST `/glucose/forecast` `{ "hours": 2 }`
→
```json
{ "generatedAt":"...", "model":"gbdt-v1",
  "points":[ { "ts":"...", "value":6.8, "lower":5.9, "upper":7.7 } ],
  "riskOfHypo": 0.07, "riskOfHyper": 0.15 }
```

---

## 4. 患者端 — 社区

### GET `/community/posts?page&size&topic&sort=latest|hot`
→ 分页 `records: [{ "id":1,"title":"...","content":"...","topic":"饮食","likeCount":12,"commentCount":3,"liked":false,"author":{"id":1,"nickname":"糖糖","avatar":null},"createdAt":"..." }]`

### GET `/community/posts/{id}` → 同结构 + `viewCount`
### POST `/community/posts` `{ "title":"...", "content":"...", "topic":"饮食", "images":[] }`
→ `{ "id":10, "status":"PENDING", "auditReason":"内容已提交，审核中" }`

> **审核是异步的**：接口只做「落库为 PENDING + 投递事件」就返回（实测 P50 15ms），
> 审核在独立线程池里完成，通常几十毫秒后状态变为 `PUBLISHED` / `REJECTED`。
> 因此返回值里的 `status` **恒为 PENDING**，不要用它判断审核结论。
>
> 前端拿结论的方式：轮询 `GET /community/posts/{id}`（作者可见自己的非公开帖），
> 或直接刷新列表。审核若因异常未完成，`ModerationSweeper` 会在 2 分钟后重新送审。
### POST `/community/posts/{id}/like` → `{ "liked":true, "likeCount":13 }`
### GET `/community/posts/{id}/comments?page&size`
### POST `/community/posts/{id}/comments` `{ "content":"...", "parentId":0 }`
### GET `/community/topics` → `[{ "name":"饮食", "count":12 }]`

---

## 5. 患者端 — 积分商城

### GET `/reward/points?page&size` → `{ "balance":320, "records":[...] }`
records: `{ "id":1,"changeAmount":10,"balanceAfter":320,"eventType":"RECORD_GLUCOSE","remark":"记录血糖","createdAt":"..." }`

### GET `/reward/mall` → `[{ "id":1,"name":"血糖试纸 50 片","pointsCost":500,"stock":20,"image":null,"description":"..." }]`
### POST `/reward/mall/{id}/exchange` `{ "quantity":1, "receiver":"张三","phone":"138...","address":"..." }`
→ `{ "orderNo":"EX20250301120000", "pointsCost":500, "balanceAfter":120 }`
### GET `/reward/orders?page&size`

---

## 6. 患者端 — 提醒与预警

### GET `/reminders` → `[{ "id":1,"label":"空腹血糖","remindTime":"07:00","weekdays":"1,2,3,4,5","enabled":true }]`
### POST `/reminders` `{ "label":"...", "remindTime":"07:00", "weekdays":"1,2,3" }`
### PUT `/reminders/{id}` · DELETE `/reminders/{id}`

### GET `/alerts?status=&page&size`
→ `records: [{ "id":1,"alertType":"HYPO","severity":"HIGH","title":"检测到低血糖","message":"...","value":3.2,"status":"NEW","createdAt":"..." }]`
### POST `/alerts/{id}/read`

---

### 回答反馈

- `POST /ai/messages/{messageId}/feedback` `{ "rating": 1|-1, "reason": "NOT_RELEVANT|WRONG_FACT|TOO_LONG|UNSAFE|OTHER", "comment": "..." }`
  → `{ "id": 1, "messageId": 26, "rating": -1, "reason": "WRONG_FACT", "comment": "..." }`

约束：

- 只能评价**自己会话**里的助手消息，否则 404（防止按 ID 探测他人回答）
- `rating` 只接受 `1` / `-1`；点踩时 `reason` 必须是枚举值，缺省为 `OTHER`
- 同一患者对同一消息重复提交是**覆盖**（唯一键 `uk_feedback_message_patient`）

### 工具结果复用的表现

`event: tool` 增加 `cached` 字段：命中会话内缓存时为 `true` 且 `latencyMs = 0`。

```json
{ "name": "get_glucose_summary", "arguments": {"days": 7},
  "result": {"avg": 7.2, "tir": 1.0}, "latencyMs": 0, "cached": true }
```

缓存键 = 会话 + 工具 + 参数，TTL 60 秒；写操作（建提醒）永不缓存。

### 工具缓存运维接口（AI 服务内部）

- `GET /v1/tools/cache/stats` → `{ entries, hits, misses, hit_rate, ttl_seconds }`

### 命中语义缓存时的差异

`done` 事件会多两个字段，其余事件序列不变（前端无需改动）：

```json
{ "provider": "cache", "cacheHit": true, "cacheSimilarity": 0.83, "latencyMs": 22.1 }
```

### 缓存运维接口（AI 服务内部）

- `GET /v1/cache/stats` → `{ enabled, entries, lookups, hits, hit_rate, threshold, ttl_seconds }`
- `DELETE /v1/cache` → `{ removed: 12 }`

> 这两个接口挂在 Python 服务上，仅供内网/运维使用，不经 Java 网关对外暴露。

## 7. 患者端 — AI 健康顾问（SSE）

### POST `/ai/chat` — `Content-Type: text/event-stream`

请求：
```json
{ "sessionId": "可选，不传则新建", "message": "我最近空腹血糖 7.8，早餐应该吃什么？" }
```

响应事件流（每条 `event:` + `data:` 单行 JSON）：

| event | data |
|---|---|
| `meta` | `{ "sessionId":"...", "messageId":1, "degraded":false, "replayed":false }` |
| `intent` | `{ "intent":"NUTRITION" }` —— 意图分类异步补发，可忽略 |
| `tool` | `{ "name":"get_glucose_summary","arguments":{...},"result":{...},"latencyMs":42 }` |
| `citation` | `{ "docId":"kb-011","title":"中国2型糖尿病膳食指南要点","score":0.86,"snippet":"..." }` |
| `delta` | `{ "text":"空腹" }` |
| `error` | `{ "code":"LLM_TIMEOUT","message":"..." }` |
| `done` | `{ "sessionId":"...","messageId":2,"promptTokens":812,"completionTokens":230,"latencyMs":3240,"firstTokenMs":820,"provider":"deepseek","degraded":false }` |

`intent` ∈ `NUTRITION | DIET | GLUCOSE_QUERY | MEDICATION | EXERCISE | EMERGENCY | OUT_OF_SCOPE | GENERAL`
`provider` ∈ `deepseek | fallback | safety-template | extractive`
`degraded=true` 表示走了本地规则降级回答，前端应提示「本次由本地规则生成」。

**失败语义**：该接口是全项目唯一使用真实 HTTP 状态码的接口——
闸门/配额拒绝返回 **429**，未登录 **401**，参数错误 **400**，响应体仍是 `{code,message}` 结构。
原因见 [ai-conversation.md §2.2](ai-conversation.md)：SSE 客户端要靠状态码决定是否进入流式解析。

**幂等**：请求体带 `clientMsgId`（前端 `crypto.randomUUID()`，重试保持不变）。
命中重复时服务端不重复调用模型，而是以 `meta.replayed=true` 重放上次回答。

### GET `/ai/conversations?page&size` → `[{ "sessionId":"...","title":"...","messageCount":6,"lastMessageAt":"..." }]`
### GET `/ai/conversations/{sessionId}/messages` → `[{ "role":"user|assistant","content":"...","createdAt":"..." }]`
### DELETE `/ai/conversations/{sessionId}`

---

## 8. 运营端

### 8.1 仪表盘
- GET `/admin/dashboard/overview`
```json
{ "patientTotal":128, "patientNewToday":6, "deviceTotal":140, "deviceOnline":112,
  "deviceFault":3, "readingToday":48, "postPending":5, "aiChatToday":37,
  "abnormalRate":0.21, "tirAvg":0.68 }
```
- GET `/admin/dashboard/trend?days=30` → `[{ "date":"...", "patients":3, "readings":48, "alerts":2, "aiChats":12 }]`
- GET `/admin/dashboard/glucose-distribution?days=7` → `[{ "bucket":"<3.9","count":12 }, { "bucket":"3.9-10.0", ...}, {"bucket":">10.0"}]`
- GET `/admin/dashboard/device-status` → `[{ "status":"ONLINE","count":112 }]`
- GET `/admin/dashboard/top-abnormal-patients?limit=5` → `[{ "patientId":1,"nickname":"...","abnormalCount":6,"tir":0.42 }]`

### 8.2 患者管理
- GET `/admin/patients?keyword=&status=&page&size`
- GET `/admin/patients/{id}` → 档案 + 绑定设备 + 最近 7 天统计
- PUT `/admin/patients/{id}/status` `{ "status":"ACTIVE|DISABLED" }`

### 8.3 设备管理
- GET `/admin/devices?keyword=&status=&page&size`
- POST `/admin/devices` `{ "sn":"GP-2025-0001","model":"GP-A1","firmwareVersion":"1.2.0" }`
- PUT `/admin/devices/{id}` `{ "model":"...","firmwareVersion":"...","status":"..." }`
- DELETE `/admin/devices/{id}`
- POST `/admin/devices/{id}/unbind`
- GET `/admin/devices/{id}` → 详情 + 绑定患者 + 近 7 天上报数

### 8.4 内容审核
- GET `/admin/posts?status=PENDING|PUBLISHED|REJECTED&keyword=&page&size`
- POST `/admin/posts/{id}/audit` `{ "action":"APPROVE|REJECT", "reason":"..." }`
- DELETE `/admin/posts/{id}`

### 8.5 AI 会话审计
- GET `/admin/ai/conversations?patientId=&page&size`
- GET `/admin/ai/conversations/{sessionId}/messages` → 含 `retrievedChunks/toolCalls/latencyMs/provider`
- GET `/admin/ai/stats?days=7` → `{ "totalChats":120,"avgLatencyMs":2800,"intentDistribution":[...],"providerUsage":[...] }`

### 8.6 知识库与评测
- GET `/admin/ai/kb/docs` → `[{ "docId":"kb-001","title":"...","category":"饮食","chunks":6 }]`
- POST `/admin/ai/kb/search` `{ "query":"低血糖怎么办", "topK":5 }` → `[{ "docId":"...","title":"...","score":0.83,"snippet":"..." }]`
- POST `/admin/ai/eval/run` → `{ "runId":3, "total":40, "passed":35, "recallAtK":0.82, "faithfulness":0.88, "refusalAcc":0.93 }`
- GET `/admin/ai/eval/runs?page&size`

### 8.7 商城运营
- GET `/admin/mall/items` · POST · PUT `/{id}` · DELETE `/{id}`
- GET `/admin/mall/orders?status=&page&size` · PUT `/admin/mall/orders/{id}/status`

### 8.8 血糖分析（全平台）

> 运营端看的是**所有患者**的聚合，与患者端 `/glucose/*`（只看自己）是两套语义。
> 运营账号没有患者身份，调用患者域接口会被鉴权拦成 401，因此单独提供本组接口。
> 计算口径（TIR / GMI / CV / 综合评分）与患者端完全一致。

- GET `/admin/glucose/summary?days=7|30|90`
  → `{ days, count, avg, fastingAvg, postprandialAvg, max, min, sd, cv, tir, tbr, tar, gmi, score, scoreLevel, coveredPatients }`
  （`coveredPatients` 为窗口内有血糖记录的患者数）
- GET `/admin/glucose/trend?days=30` → `[{ date, avg, fasting, postprandial, min, max, count }]`
- GET `/admin/glucose/hourly-distribution?days=30` → `[{ hour, avg, count, highRate }]`（24 条，`highRate` 为该小时 >10.0 的占比）
- GET `/admin/glucose/period-distribution?days=30` → `[{ period, avg, count, inRangeRate }]`

### 8.10 AI 反馈

- `GET /admin/ai/feedback?page&size&rating` → 分页；`rating=-1` 即 badcase 池
  每条带 `question` / `answer` / `intent` / `retrievedDocs`（由 message_id 回查，不冗余存储）
- `GET /admin/ai/feedback/stats?days=7` → `{ total, good, bad, goodRate, badReasons:[{reason,count}] }`
- `GET /admin/ai/feedback/golden-drafts?limit=20` → 评测用例草稿数组
  （`query` + `expected_docs` + `must_include: []`，人工补齐后并入 golden set）

### 8.9 系统
- GET `/admin/audit-logs?page&size`
- GET `/admin/config` → `[{ "key":"ai.enabled","value":"true","description":"..." }]`
- PUT `/admin/config/{key}` `{ "value":"false" }`
---

## 9. 文件上传

图片统一走「先上传拿地址，再随业务提交引用」两步。之所以不把文件塞进发帖请求：
图片体积大、失败要单独重试，与「发一条文字帖」是两种失败语义。

### 9.1 上传

- `POST /api/v1/files`（`multipart/form-data`，字段名 `file`）
  - 需要登录：患者 token 或管理员 token 均可
  - 仅接受 **JPEG / PNG**，按**文件头魔数**判定，不看扩展名与 `Content-Type`
  - 单文件 ≤ 5MB；解码后像素 ≤ 4000 万（防解压炸弹）
  - 服务端会**重新编码**：EXIF、注释段、追加在文件尾的负载全部丢弃
  - 相同内容（SHA-256 一致）直接复用已有文件，返回同一地址

```json
{ "code": 0, "data": { "url": "/api/v1/files/2026/12/021afc845c984c1681fa164da33ae2cd.png", "size": 908 } }
```

失败语义：

| 场景 | HTTP | code |
|---|---|---|
| 未登录 | 401 | 40100 |
| 文件为空 | 200 | 40010 |
| 超过 5MB | **413** | 41300 |
| 非 JPG/PNG（含伪装） | 200 | 41500 |

### 9.2 读取

- `GET /api/v1/files/{yyyy}/{MM}/{name}` —— **匿名可访问**
  - 响应头 `Cache-Control: public, max-age=31536000, immutable` + `X-Content-Type-Options: nosniff`
  - 安全性来自「UUID 键不可枚举 + 只回图片 + nosniff」，与对象存储的公开读模型一致

### 9.3 业务侧约束

帖子创建时 `images` 数组必须满足：

- 最多 **9 张**
- 每个地址必须以 `/api/v1/files/` 开头（**拒绝外部链接**，防止热链与追踪像素注入）

不满足返回 `40000`。
