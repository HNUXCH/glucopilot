# 架构设计

## 1. 分层

```
┌─────────────────────────────────────────────────────────────┐
│ 表现层    web-patient（患者 H5）  web-admin（运营后台）         │
├─────────────────────────────────────────────────────────────┤
│ 接入层    JWT 双域鉴权 · CORS · 全局限流 · traceId 透传        │
├─────────────────────────────────────────────────────────────┤
│ 应用层    各领域 Controller → Service（编排、事务边界）         │
├─────────────────────────────────────────────────────────────┤
│ 领域层    auth / patient / device / glucose / community /     │
│          reward / alert / ai / admin / system                 │
├─────────────────────────────────────────────────────────────┤
│ 基础设施  MyBatis-Plus · Caffeine/Redis · HttpClient · 线程池  │
├─────────────────────────────────────────────────────────────┤
│ 外部依赖  ai-service(Python) · MySQL/H2                       │
└─────────────────────────────────────────────────────────────┘
```

**为什么是"模块化单体"而不是微服务**：业务边界清晰但数据强关联（患者-设备-血糖-帖子-积分），
拆成微服务会引入分布式事务与跨服务查询成本。当前按包分层、领域内高内聚，
后续按包拆服务的成本很低（`ai` 已经事实上是独立进程）。

## 2. 领域划分与依赖方向

```
        ┌─────────┐
        │  admin  │  只做聚合查询与编排，不持有业务规则
        └────┬────┘
             │ 依赖
   ┌─────────┼──────────┬──────────┬──────────┐
   ▼         ▼          ▼          ▼          ▼
patient  device     glucose   community   reward
   ▲         ▲          │          │          ▲
   │         └──────────┤          │          │
   │                    ▼          ▼          │
   │              ┌──────────────────────┐    │
   └──────────────│   common/event 事件   │────┘
                  │  GlucoseRecordedEvent │
                  └──────────────────────┘
```

**`file` 是被依赖的叶子模块**：它只依赖 `common`（安全上下文、错误码），
提供上传与读取能力；`community` 在发帖时引用图片地址，并在入库前校验地址来源，
避免把外链/追踪像素写进帖子。

**跨领域解耦用领域事件**：记录血糖是高频操作，不应该同步调用预警、积分两个模块。
`GlucoseService` 只负责落库并 `publishEvent`，`GlucoseAlertListener`（预警）与
`PointsService`（积分）各自 `@EventListener` 消费。后续要换成 RocketMQ 只是把
`ApplicationEventPublisher` 换成 MQ producer。

## 3. 数据模型（20 张表）

| 分组 | 表 | 说明 |
|---|---|---|
| 身份 | `sys_admin` `patient` | 运营账号 / 患者档案 |
| 设备 | `device` `device_bind_log` | 血糖仪 + 绑定流水（一机一人） |
| 数据 | `glucose_reading` | 血糖记录（含 level 冗余） |
| 社区 | `post` `comment` `post_like` | 帖子 / 评论 / 点赞 |
| 激励 | `points_record` `mall_item` `exchange_order` | 积分流水 / 礼品 / 订单 |
| AI | `ai_conversation` `ai_message` `ai_eval_run` | 会话 / 消息审计 / 评测 |
| 提醒 | `health_alert` `reminder` | 预警 / 测糖提醒 |
| 系统 | `audit_log` `app_config` | 操作审计 / 热配置 |

关键设计：
- `glucose_reading.level` 冗余存储（LOW/IN_RANGE/HIGH/VERY_HIGH），避免每次统计都做区间判断
- `points_record.biz_id` 作为幂等键，配合 `(patient_id, event_type, biz_id)` 查询去重
- `ai_message` 同时承担**审计日志**职责（见 [ai-conversation.md](ai-conversation.md)）

## 4. 关键决策记录（ADR）

### ADR-1：AI 编排放在 Python，业务留在 Java

| 方案 | 优点 | 缺点 |
|---|---|---|
| 全 Java（Spring AI / LangChain4j） | 单栈、无跨进程 | AI 生态弱、评测/向量检索造轮子 |
| **Java 业务 + Python AI（采用）** | 各用所长、AI 可独立扩缩容 | 需要定义契约、多一层网络 |
| 全 Python | AI 生态强 | 业务一致性（事务/鉴权）不如 Java |

选择拆分的直接收益：Python 侧可以独立发布模型更新，不影响业务中台；
Java 侧的 `AiClient` 只依赖 SSE 契约，换模型供应商时业务代码零改动。

### ADR-2：默认 H2，生产 MySQL

面试官/使用者 `git clone` 后不需要装数据库即可跑起来，这对项目可复现性至关重要。
代价是需要规避方言差异（`VALUE` 保留字、`CAST AS DATE` 的返回类型、`LIMIT` 语法），
这些差异已通过 `RowMaps` 工具与显式列名统一处理。

### ADR-3：LLM Provider 可插拔，但运行时只走真实模型

Provider 是接口，实现有 DeepSeek 与 OpenAI 兼容两种；**测试另有一个离线桩**，
但它只允许在 `APP_ENV=test` 下创建，运行时工厂会直接拒绝，避免线上悄悄给出非模型回答。

缺 Key 时服务**启动失败**而不是降级——配置问题应该在部署阶段暴露。
运行时真正的降级只有一种：模型调用失败 → 回落本地规则模板，并标记 `degraded=true`。
好处：
1. 没有 API Key 也能演示全部能力
2. CI 里可以跑稳定的回归测试（不受模型随机性影响）
3. 真实模型故障时的降级路径本身就是可用的

### ADR-4：单体模块化 + 事件解耦

见 §2。用 Spring 进程内事件替代 RPC，保留后续替换为 MQ 的接口形状。

### ADR-5：双域 JWT 而非统一账号体系

患者与运营人员的生命周期、权限模型、登录方式完全不同（患者走小程序 openId，
运营走账号密码 + 锁定策略）。用 `typ` claim 区分两套 token，
`SecurityConfig` 按 URL 前缀隔离，避免"一个 token 通吃"的风险。

### ADR-6：内容审核异步化 + 补偿扫描

审核要调模型（单次最长 3s），不应该出现在发帖请求路径上。改成
`INSERT(PENDING)` → `publishEvent` → 立即返回，监听器用 `@TransactionalEventListener(AFTER_COMMIT)`
+ 独立线程池消费。

为什么不是普通 `@EventListener`：它在事务提交前触发，事务回滚时审核线程可能处理一条不存在的帖子。

为什么线程池用 `AbortPolicy`：`CallerRunsPolicy` 会把任务顶回调用线程，等于悄悄退化成同步。

可靠性的代价是"可能丢"：线程池拒绝、进程重启、模型超时都会让帖子卡在 PENDING。
因此配 `ModerationSweeper` 定时扫描（60s 一次、2 分钟阈值、单批 20 条）重新送审，
审核方法内部先校验状态再更新，保证重复执行安全。

## 5. 安全设计

| 风险 | 措施 |
|---|---|
| 越权访问会话 | `sessionId` + `patient_id` 双条件校验 |
| 密码爆破 | 连续 5 次失败锁定 15 分钟（Caffeine 计数） |
| 越权操作 | 患者只能操作自己的资源（每个 Service 方法都校验归属） |
| 敏感信息泄漏 | 运营端手机号脱敏；AI 服务只能读聚合数据 |
| 注入 | MyBatis 全部使用 `#{}` 参数绑定，无字符串拼接 |
| 接口刷量 | 三级限流（见 performance.md） |
| 内容风险 | 规则 + 模型两段式审核 |
| 医疗合规 | 每条 AI 回答强制免责声明，急症场景升级提示 |

## 6. 可观测性

- **链路**：`TraceIdFilter` 注入 `traceId` → MDC → 日志 → 响应头 → 透传给 Python 服务
- **指标**：Micrometer + Prometheus（`/actuator/prometheus`）
  - `ai_stream_active` 实时并发流
  - `ai_stream_ttft` / `ai_stream_duration` 首字与总耗时分位
  - `ai_stream_rejected` / `success` / `failure` / `fallback` 结果分布
- **审计**：`audit_log` 记录所有运营写操作（谁、什么时候、对什么资源、traceId）

## 7. 目录与包约定

```
com.glucopilot.<domain>
├── entity/      数据库实体（MyBatis-Plus 注解）
├── mapper/      BaseMapper + 少量注解 SQL
├── dto/         请求/响应 record（按域聚合在一个文件，避免文件爆炸）
├── service/     业务编排（事务边界在这里）
└── controller/  只做参数绑定与响应包装，不写业务
```

例外：`ai/support`（并发闸门、熔断、SSE 封装）、`common/*`（横切关注点）。
