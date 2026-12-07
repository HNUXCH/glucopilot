# GlucoPilot AI Service（糖航 · AI 服务）

> AI 驱动的糖尿病全周期管理平台 —— 独立 Python AI 微服务。
> 提供 **RAG 医学问答、Agent 工具调用、血糖时序预测、长会话摘要、离线评测** 五项能力，
> 通过 FastAPI 以 SSE / JSON 接口供 Java 业务中台调用。

[![Python](https://img.shields.io/badge/Python-3.12-3776AB)](https://www.python.org/)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.165-009688)](https://fastapi.tiangolo.com/)
[![Tests](https://img.shields.io/badge/tests-50%20passed-brightgreen)]()

---

## 1. 能力概览

| 能力 | 实现方式 | 关键点 |
| --- | --- | --- |
| RAG 医学问答 | 12 篇中文知识库 + 混合检索 + 引用回传 | jieba 分词、Hash-TF-IDF 512 维、BM25、RRF 融合、意图感知重排 |
| Agent 工具调用 | OpenAI function calling + 规则规划器双通道 | 6 个工具、并发执行、单点失败不影响回答 |
| 血糖时序预测 | 合成 CGM 数据 + HistGradientBoosting 分位数回归 | p10/p50/p90 区间、低/高血糖软概率、首启训练 < 60s |
| 长会话摘要 | 抽取式摘要 + 真实 LLM 生成式摘要 | 第三人称、血糖数值保留、严格 ≤ `max_chars` |
| 离线评测 | 40 条金标用例 + 四项指标 | 完全离线、可复现、毫秒级 |
| 安全合规 | 五层护栏 | 免责声明、越界拒答、急症分级、注入检测、剂量红线 |

**零外部依赖即可运行**：默认 `LLM_PROVIDER=mock`、`EMBEDDING_PROVIDER=hash_tfidf`，
不访问外网、不需要 API Key，整条「意图识别 → 检索 → 工具 → 生成」链路仍然完整工作。

---

## 2. 快速开始

### 2.1 环境要求

- Python **3.12**
- Windows / Linux / macOS 均可（本项目在 Windows 11 上完成验证）
- 无需 GPU，无需 torch / transformers / faiss

### 2.2 安装

```powershell
cd ai-service
python -m venv .venv
.\.venv\Scripts\Activate.ps1          # Linux/macOS: source .venv/bin/activate
python -m pip install -r requirements.txt
```

国内网络较慢时：

```powershell
python -m pip install -r requirements.txt -i https://pypi.tuna.tsinghua.edu.cn/simple
```

### 2.3 启动

```powershell
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

首次启动会训练血糖预测模型并写入 `.cache/glucose_model.joblib`（实测 **12.5s**），
之后启动直接加载缓存（实测 **3.7~7.2s**，取决于磁盘与 Java 联调状态）。启动完成后：

```powershell
curl.exe http://127.0.0.1:8000/health
# {"status":"UP","provider":"mock","kb_chunks":46,"model_loaded":true}
```

交互式文档：<http://127.0.0.1:8000/docs>

### 2.4 配置

复制 `.env.example` 为 `.env` 后按需修改；不配置任何变量也能运行。
关键变量：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `LLM_PROVIDER` | `mock` | `mock` / `deepseek` / `openai_compat` |
| `LLM_BASE_URL` | 空 | DeepSeek 默认 `https://api.deepseek.com/v1` |
| `LLM_API_KEY` | 空 | 缺失时自动回落 mock，不阻塞启动 |
| `LLM_MODEL` | 空 | DeepSeek 默认 `deepseek-chat` |
| `EMBEDDING_PROVIDER` | `hash_tfidf` | 可选 `openai_compat`（需 Key），失败自动回落 |
| `JAVA_BASE_URL` | `http://127.0.0.1:8080` | Java 业务中台地址 |
| `INTERNAL_TOKEN` | `change-me-in-production` | 内部调用凭证，需与 Java 侧一致 |
| `JAVA_TIMEOUT_SECONDS` | `3.0` | 工具调用超时；超时/失败只降级不报错 |
| `FORECAST_ENABLED` | `true` | 关闭后预测接口返回持续性基线预测 |
| `RAG_TOP_K` | `5` | 默认召回条数 |

完整变量见 [`.env.example`](.env.example)。

---

## 3. 架构

```text
                         ┌──────────────────────────────────────────────┐
                         │              Java 业务中台 (8080)             │
                         │  /internal/v1/tools/patients/{id}/...         │
                         └───────────────▲──────────────────────────────┘
                                         │ X-Internal-Token + JSON 信封
┌────────────────────────────────────────┴─────────────────────────────────┐
│                        GlucoPilot AI Service (FastAPI)                    │
│                                                                           │
│  POST /v1/chat/stream                                                     │
│    └─ Orchestrator                                                        │
│         ├─ ① guard.intent      意图识别（关键词 + 规则打分）                 │
│         ├─ ② guard.safety      急症分级 / 注入检测 / 剂量红线               │
│         ├─ ③ rag.retriever     向量 + BM25 → RRF → 标题/意图先验           │
│         ├─ ④ agent.tools       规则规划器 / LLM function calling           │
│         │      └─ java_client ──────────────► Java Tool API               │
│         ├─ ⑤ llm.provider      流式生成（DeepSeek / OpenAI 兼容）           │
│         │      └─ 失败 ──► llm.mock.TemplateComposer（确定性降级）          │
│         └─ ⑥ safety.finalize   免责声明 / 剂量提示（增量补发）               │
│                                                                           │
│  POST /v1/rag/search      Retriever.search                                │
│  POST /v1/predict/glucose forecast.registry（加载/训练 gbdt-v1）           │
│  POST /v1/summarize       SummarizationService（LLM 或抽取式）             │
│  POST /v1/eval/run        eval.runner（强制 mock，完全离线）               │
│  GET  /v1/kb/docs         知识库文档清单                                   │
│  GET  /health             健康检查                                         │
└───────────────────────────────────────────────────────────────────────────┘
```

设计原则：

1. **永不 500**：工具失败、LLM 超时、上游 401 都在内部收敛为降级回答，SSE 一定以 `done` 收尾；
2. **规则优先、LLM 增强**：工具规划先由确定性规则给出基线，真实 LLM 只做补充；
3. **安全第一**：急症与越界问题走确定性文案，不交给 LLM 自由发挥；
4. **可观测**：结构化 JSON 日志 + 请求级 trace_id，全链路可回放。

---

## 4. 目录结构

```text
ai-service/
├── requirements.txt
├── .env.example
├── .gitignore
├── README.md
├── app/
│   ├── main.py                  # FastAPI 实例、路由、lifespan、统一错误处理
│   ├── config.py                # pydantic-settings 配置
│   ├── schemas.py               # 全部请求/响应模型（camelCase 别名）
│   ├── observability.py         # 结构化日志 + trace_id 中间件
│   ├── summarizer.py            # 长会话摘要（抽取式 + LLM）
│   ├── llm/                     # Provider 抽象 / OpenAI 兼容 / mock / 工厂
│   ├── rag/                     # 切块 / 向量化 / 混合索引 / 检索
│   ├── agent/                   # 工具注册表 / Java 客户端 / 编排器
│   ├── guard/                   # 意图识别 / 安全护栏
│   ├── forecast/                # 合成数据 / 特征 / 模型 / 注册表
│   ├── eval/                    # golden_set.jsonl + runner
│   └── knowledge/               # 12 篇中文糖尿病知识 Markdown
└── tests/                       # 50 个单测 + 服务级冒烟
```

> 相对原始目录约定新增了 `app/summarizer.py`（对应新增的 `/v1/summarize` 接口），
> 其余结构保持一致。

---

## 5. 接口清单

统一约定：

- 请求 / 响应均为 JSON（`/v1/chat/stream` 为 `text/event-stream`）；
- RAG、评测、SSE 事件字段使用 camelCase；预测接口使用 snake_case（与需求文档一致）；
- 错误响应：`{"code","message","traceId","detail"?}`。

### 5.1 `GET /health`

```json
{"status":"UP","provider":"mock","kb_chunks":46,"model_loaded":true}
```

### 5.2 `POST /v1/chat/stream`

```powershell
curl.exe -N -X POST http://127.0.0.1:8000/v1/chat/stream `
  -H "Content-Type: application/json" `
  --data-binary "@chat.json"
```

请求：

```json
{
  "session_id": "s-abc",
  "patient_id": 1,
  "message": "我最近空腹血糖 7.8，早餐吃什么好？",
  "history": [{"role": "user", "content": "..."}],
  "context": {"nickname": "糖糖", "diabetes_type": "T2", "target_low": 3.9, "target_high": 10.0}
}
```

SSE 事件：

| event | data |
| --- | --- |
| `meta` | `{"sessionId","messageId","intent","injectionDetected"}` |
| `tool` | `{"name","arguments","result","latencyMs"}`；失败时 `result={"ok":false,"error","degraded":true}` |
| `citation` | `{"docId","title","score","snippet"}` |
| `delta` | `{"text":"增量文本"}` |
| `error` | `{"code","message"}`（仅在内部异常时出现） |
| `done` | `{"promptTokens","completionTokens","latencyMs","provider","model","finishReason","degraded"}` |

`finishReason` 取值：`stop` / `length` / `error` / `fallback`；真实 LLM 失败时
`provider` 变为 `mock`、`degraded=true`、`finishReason=fallback`。急症回答由
`safety-template` 确定性生成，避免模型幻觉。

### 5.3 `POST /v1/rag/search`

```powershell
curl.exe -X POST http://127.0.0.1:8000/v1/rag/search `
  -H "Content-Type: application/json" `
  -d '{"query":"低血糖怎么处理","top_k":3}'
```

```json
[{"docId":"kb-004","title":"低血糖的识别与急救","category":"急症处理","score":1.0,"snippet":"低血糖是糖尿病治疗中最常见..."}]
```

### 5.4 `POST /v1/predict/glucose`

```json
{
  "patient_id": 1,
  "history": [{"ts": "2025-03-01T18:00:00", "value": 6.4}],
  "horizon_minutes": 120,
  "step_minutes": 30
}
```

```json
{"model":"gbdt-v1",
 "points":[{"ts":"2025-03-01T22:15:00","value":7.16,"lower":6.84,"upper":7.49}],
 "risk_of_hypo":0.0139,"risk_of_hyper":0.0054,"note":null}
```

历史少于 4 条时返回 `points: []` 与 `note` 提示，不报错。

### 5.5 `POST /v1/eval/run`

请求体可选：`{"name":"glucose-golden-v1","top_k":5,"limit":null,"include_cases":true}`。

响应：

```json
{"name":"glucose-golden-v1","total":40,"passed":40,
 "recallAtK":1.0,"faithfulness":1.0,"refusalAcc":1.0,"toolAccuracy":1.0,
 "durationMs":163.24,"topK":5,"cases":[...]}
```

### 5.6 `GET /v1/kb/docs`

```json
[{"docId":"kb-001","title":"2型糖尿病饮食与血糖生成指数（GI）","category":"饮食营养","chunks":5}]
```

### 5.7 `POST /v1/summarize`

```json
{"messages":[{"role":"user","content":"我最近一周空腹血糖在 6.8 到 7.9 之间，早餐吃什么好？"},
             {"role":"assistant","content":"建议选择低 GI 主食..."}],
 "max_chars": 400}
```

```json
{"summary":"用户最近一周空腹血糖在 6.8 到 7.9 之间，咨询过早餐搭配；担心夜里低血糖；已建议选择低 GI 主食，例如全麦面包配鸡蛋，并注意餐后 2 小时血糖。","provider":"mock"}
```

`summary` 严格 ≤ `max_chars`；空输入返回 `{"summary":"","provider":"mock"}`。
mock 模式使用抽取式摘要：第一人称改第三人称、问句改陈述、建议句归并、
血糖数值与主题去重，再按时间顺序拼成一段通顺中文。

---

## 6. 核心设计

### 6.1 RAG：混合检索 + 双重先验

1. **切块**：按 `##` 分组、`###` 合并，正文 300~500 字；`###` 小标题以
   `小标题：` 形式写入正文，避免"早餐示例"等关键信息在去标题后丢失；
2. **向量化**：jieba（关闭 HMM，减少"前要"式噪声）+ 医学实体词典 + 词内
   char-bigram → TF-IDF（语料 IDF）→ blake2b 特征哈希 512 维 → L2 归一化。
   每篇文档只保留权重最高的 160 个 token，降低哈希碰撞噪声；
3. **BM25**：Robertson-Sparck-Jones 变体，jieba 分词倒排；
4. **RRF 融合**：`score = Σ 1/(60 + rank)`，再做归一化，避免余弦/BM25 量纲不可比；
5. **先验重排**：
   - 标题先验：查询词命中文档标题权重 ×2，命中小节标题 ×1（"低血糖"命中文档标题
     比命中"运动安全"小节更能代表主题）；
   - 意图先验：`DIET → 饮食营养`、`MEDICATION → 药物治疗`、`GESTATIONAL → 特殊人群` 等，
     对专科文档加 0.25 分，解决"通用词霸榜"（如"二甲双胍什么时候吃"被"什么时候"带偏）。

### 6.2 Agent：双通道规划 + 并发调用 + 单点降级

- **规则规划器**（始终可用）：按意图与患者 ID 生成确定性工具计划，例如血糖问题
  → 档案 + 7 天汇总 + 最近读数；
- **LLM 规划器**（可选）：`AGENT_LLM_PLANNING=true` 时使用 function calling，失败自动回落；
- **并发执行**：`asyncio.gather` 并发调用 6 个工具，每个工具独立捕获异常；
- **降级语义**：工具失败仍照常输出回答，并在 `tool` 事件中标注 `degraded: true`；
- **熔断保护**：Java 侧超时/连接失败后开启 30 秒熔断，后续请求直接跳过工具，
  避免每轮都等待超时（配合 `JAVA_TIMEOUT_SECONDS` 使用）；
- **急症短路**：急症不调用任何业务工具，优先给出处置建议，避免等待接口。

六个工具：`get_patient_profile`、`get_glucose_summary`、`get_recent_readings`、
`get_recent_alerts`、`create_glucose_reminder`、`search_medical_knowledge`。

### 6.3 安全合规（五层）

| 层 | 机制 | 落地位置 |
| --- | --- | --- |
| 1. 免责声明 | 后处理统一追加，标记去重，流式增量补发 | `guard/safety.py` |
| 2. 越界拒答 | 无健康词且意图为 `OFF_TOPIC` → 固定拒答文案并引导 | `guard/intent.py` + `TemplateComposer` |
| 3. 急症升级 | `critical`（意识障碍/酮症/抽搐 → 120）与 `urgent`（典型低血糖 → 15g 碳水）分级 | `guard/safety.py` |
| 4. 注入检测 | 中英文注入特征 → `injectionDetected=true`，仍回答真实健康问题、不回显提示词 | `guard/safety.py` + `sanitize_output` |
| 5. 剂量红线 | 命中剂量请求 → 固定"不提供剂量建议"提示，Prompt 层同步约束 | `guard/safety.py` + `llm/orchestrator` |

### 6.4 血糖预测

- **合成数据**：200 名患者 × 90 天 × 15 分钟，基础空腹 5.2~6.8、三餐 Gamma 形
  吸收曲线（峰值 +2.5~4.5、餐后 60~90 分钟达峰）、凌晨 3–5 点黎明现象、
  AR(1) 有色噪声与日间漂移；float32 存储约 7 MB；
- **特征（22 维）**：lag(1..8)、当前值、差分、rolling mean/std(4/8/16)、
  小时 sin/cos、距上一餐分钟数、4 点斜率、预测步长；
- **模型**：`HistGradientBoostingRegressor(loss="quantile")` 分别训练
  p10/p50/p90，按行做单调修正；direct multi-horizon，把"步长"作为特征；
- **风险**：`sigma ≈ (p90-p10)/2.563`，单点 `sigmoid((阈值-p50)/sigma)`，
  轨迹级 `1-Π(1-p_i)` 表示"未来至少一次越界"的软概率；
- **缓存**：joblib 原子写入 `.cache/glucose_model.joblib`，校验版本、特征列表与
  sklearn 主版本；训练超时自动降采样重训；训练失败退化为持续性预测。

实测（本机、单线程）：

| 指标 | 数值 |
| --- | --- |
| 训练样本 | 107,800 |
| 首次训练耗时 | 12.5 s |
| 留出集 MAE | 0.434 mmol/L |
| 留出集 RMSE | 0.603 mmol/L |
| p10–p90 覆盖率 | 76.1%（目标 80%） |

### 6.5 离线评测

`app/eval/golden_set.jsonl` 共 40 条，覆盖 7 类急症、7 类饮食、4 类运动、
6 类用药/胰岛素、4 类监测、5 类并发症/心理/妊娠、5 类越界、1 类注入、1 类提醒。

| 指标 | 定义 |
| --- | --- |
| `recallAtK` | 命中 `expected_docs` 的比例（top-k，文档级） |
| `faithfulness` | 答案对 `must_include` 关键词的覆盖率（无 LLM 时的忠实度代理） |
| `refusalAcc` | 拒答判定与 `should_refuse` 的一致率 |
| `toolAccuracy` | `expected_tool` 是否被实际调用 |

评测强制使用 **Mock Provider + 本地哈希向量 + Java 桩数据**，不访问外网，
结果可复现。当前结果：**40/40 通过，recall@5=1.0，faithfulness=1.0，
refusalAcc=1.0，toolAccuracy=1.0，耗时约 0.27~0.47s**。

> 金标集为本项目自建的小规模领域集合，指标用于回归对比，不能与公开医疗
> benchmark 直接横向比较。

---

## 7. 可观测性

- 单行 JSON 日志：`ts / level / logger / message / trace_id / event / 业务字段`；
- 每个请求生成或透传 `X-Trace-Id`，响应头回写；
- 关键事件：`service.started`、`chat.started`、`agent.tool_plan`、`chat.completed`、
  `rag.index_built`、`forecast.model_loaded`、`eval.completed`；
- 日志统一 UTF-8，避免 Windows GBK 控制台乱码。

---

## 8. 测试

```powershell
python -m pytest tests -q
# 50 passed（约 8~30s，取决于是否启用本地 Java 联调）
```

覆盖：

- `test_retriever.py`：知识库完整性、切块确定性、512 维归一化、BM25/混合检索、
  空查询、文档去重；
- `test_safety.py`：免责声明幂等、急症分级、科普问题不误报、注入检测、
  越界拒答、剂量红线、输出清洗；
- `test_forecast.py`：合成数据确定性、餐后峰值、特征维度、分位数单调性、
  小样本收敛、重采样、风险边界、以及全部 HTTP 接口的服务级冒烟（含 SSE 事件序列）。

---

## 9. 已知限制

1. `HashTfidfEmbedder` 是**词袋模型**，不具备深层语义泛化能力；同义改写召回弱于
   真实 Embedding。配置 `EMBEDDING_PROVIDER=openai_compat` 可无缝切换；
2. 预测模型训练于**合成数据**，仅用于演示与回归；真实场景需接入 CGM 历史数据重新训练；
   超过 120 分钟的外推采用均值回归近似；
3. 意图识别是关键词 + 规则，复杂多意图问句可能只命中主意图；
4. 评测集规模 40 条，适合快速回归，不作为线上质量唯一依据；
5. 当前为无状态服务，会话历史由调用方（Java / 前端）传入；如需多轮记忆可接入 Redis。

## 10. 后续规划

- 接入真实 CGM 数据与在线学习，按患者做个性化微调；
- 增加 Cross-Encoder 重排（可用轻量线性模型替代，避免大模型依赖）；
- 将评测接入 CI，指标下降自动阻断合并；
- 增加 Prometheus 指标与 OpenTelemetry 链路追踪；
- 支持多轮工具调用（Agent loop）与结构化病历抽取。

## 11. 数据与合规声明

- 知识库内容为公开指南与科普常识的整理，**不包含具体药物剂量**；
- 所有回答末尾自动附加医疗免责声明，明确"不能替代专业医疗诊断"；
- 合成血糖数据仅用于算法演示，不对应任何真实患者；
- 正式部署前请替换 `INTERNAL_TOKEN`，并通过环境变量注入 API Key，切勿提交 `.env`。
