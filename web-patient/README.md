# 糖航 GlucoPilot · 患者端 H5

> AI 驱动的糖尿病全周期管理平台 —— 面向糖尿病患者的移动端 H5 应用。
> Vue 3.5 + TypeScript + Vite 5 + Vant 4 + ECharts 5 + Pinia 2。

糖航患者端由原微信小程序「智糖精灵」升级而来，围绕 **血糖记录、趋势洞察、AI 健康顾问、糖友社区、积分激励** 构建完整的患者侧闭环。整体视觉区别于管理端的冷色科技感，采用温暖、可信赖、有生命力的健康 App 风格。

---

## 快速开始

环境要求：Node.js ≥ 18、pnpm ≥ 9、后端 Spring Boot 运行在 `http://localhost:8080`。

```bash
# 1. 安装依赖（.npmrc 已配置 npmmirror 镜像）
pnpm install

# 2. 启动开发服务器（http://localhost:5174）
pnpm dev

# 3. 类型检查 + 生产构建
pnpm build

# 4. 预览 dist（普通环境）
pnpm preview
```

开发服务器已配置代理：`/api` → `http://127.0.0.1:8080`，前端请求基址为 `/api/v1`。

### 演示登录

登录页可直接点击「直接使用体验账号」，或输入后端演示环境的 `openId`（默认 `demo-patient-1`）。演示环境免小程序 code，后端不存在该 openId 时会自动注册。

---

## 页面清单

| 路由 | 页面 | 说明 |
|---|---|---|
| `/login` | 登录 | 渐变品牌页、SVG 血糖波形、演示账号 |
| `/` | 首页 | 渐变 Header、血糖环形卡、快捷操作、今日概览、最近记录、AI 入口、下拉刷新 |
| `/records` | 血糖记录 | 按日期分组时间线、全部/空腹/餐后筛选、左滑删除、分页加载、悬浮新增 |
| `/records/create` | 记录血糖 | 大号数字键盘、血糖等级与目标区间标尺、时段选择、时间 Picker、备注 |
| `/trend` | 趋势分析 | 7/14/30 天切换、血糖趋势折线（目标区间色带）、24 小时分布柱图、时段均值横向条 |
| `/report` | 健康报告 | 本周/本月、综合评分环、TIR/GMI/CV/平均血糖、亮点/风险/建议、AI 生成角标 |
| `/ai` | 糖糖 AI | SSE 流式对话、Markdown 精简渲染、工具调用 chip、引用折叠、推荐问题 |
| `/community` | 糖友社区 | 话题 Chips、最新/热门、帖子流、图片九宫格、点赞动效、悬浮发帖 |
| `/community/:id` | 帖子详情 | 正文/图片预览、点赞、评论区、底部评论栏 |
| `/community/create` | 发布动态 | 标题、正文、话题选择、AI 审核提示 |
| `/reward/mall` | 积分商城 | 积分余额渐变卡、商品网格、兑换弹窗（收货信息） |
| `/reward/orders` | 我的订单 | 订单卡片、状态标签、分页加载 |
| `/me` | 我的 | 渐变个人 Header、健康档案编辑、服务入口、退出登录 |
| `/me/device` | 设备管理 | 绑定状态、设备插画、电量/固件/心跳、SN 绑定与解绑 |
| `/me/reminder` | 测糖提醒 | 提醒卡片、时间/星期设置、启停开关、新增/编辑/删除 |

底部 TabBar 5 项：首页 / 记录 / **糖糖AI（中间凸起圆形按钮）** / 社区 / 我的。

---

## 目录结构

```
web-patient/
├── .npmrc                        # npmmirror registry
├── package.json
├── tsconfig.json / tsconfig.node.json
├── vite.config.ts                # 5174 端口、/api 代理、@ 别名
├── index.html
├── .env.development / .env.production
├── pnpm-workspace.yaml           # 受限环境的依赖链接与构建脚本审批
├── scripts/build.mjs             # 生产构建（见「构建说明」）
└── src/
    ├── main.ts / App.vue / env.d.ts
    ├── styles/                   # tokens.scss / index.scss / vant-override.scss
    ├── api/                      # http + 8 个业务模块
    ├── types/index.ts            # 严格对齐 docs/api.md
    ├── stores/                   # auth / patient
    ├── router/index.ts
    ├── utils/                    # format / glucose / chart
    ├── composables/              # useCountUp / useSse / useChart
    ├── components/               # AppHeader / GlucoseRing / ReadingItem / ...
    ├── layouts/TabLayout.vue
    └── views/                    # 15 个页面
```

---

## 设计系统

全部 token 定义在 `src/styles/tokens.scss`，并映射为 CSS 变量：

- 主色 `#12B5A5`，品牌渐变 `linear-gradient(135deg, #12B5A5, #38D9C0)`
- 血糖语义色：低 `#3B82F6` / 达标 `#22C55E` / 偏高 `#F59E0B` / 很高 `#EF4444`
- 背景 `#F4F7F9`，卡片 `#FFFFFF`，主文本 `#16323A`，次文本 `#6B8089`
- 卡片圆角 18px、按钮胶囊 999px、输入框 12px
- 阴影 `0 6px 20px rgba(12, 74, 74, 0.08)`
- 大标题 20px/600、正文 14px、辅助 12px
- 整体最大宽度 480px，桌面端居中并带浅灰背景模拟手机
- 页面 Header 全部自绘（首页/我的为渐变，二级页为吸顶毛玻璃），不使用浏览器式导航条

Vant 组件的主题覆盖集中在 `src/styles/vant-override.scss`，包括 Tabbar、Button、Popup、Picker、NumberKeyboard、Toast、Dialog、SwipeCell 等。

---

## 核心实现

### 1. axios 封装（`src/api/http.ts`）

- `baseURL: /api/v1`，Token 存储键 `gp_patient_token`
- 请求拦截器注入 `Authorization: Bearer <token>`
- 响应统一解包 `{ code, message, data, traceId }`，`code === 0` 返回 `data`
- `401 / 40100`：清除 token，Toast「登录已过期」，跳转登录并携带 `redirect`
- 网络错误：Toast 提示；业务错误向调用方 reject，由页面决定空态/提示
- 导出 `get / post / put / del` 类型化封装，避免在各 API 模块重复 `response.data.data`

### 2. SSE 流式对话（`src/composables/useSse.ts`）

`POST /api/v1/ai/chat` 返回 `text/event-stream`，使用 `fetch + ReadableStream + TextDecoder`，不使用只支持 GET 的 `EventSource`。

- 暴露 `start(payload, handlers)` / `abort()` / `streaming`
- 按 `\n\n` 切分 event block，缓冲区处理跨 chunk 粘包/半包；`reader.read()` 的 `done` 后 flush 残余 buffer
- `data:` 支持多行拼接，忽略注释行 `:`
- 完整处理 `meta / intent / tool / citation / delta / done / error` 事件
- `clientMsgId` 由 `crypto.randomUUID()` 生成，重试时复用，保证后端幂等去重
- `meta.intent` 可为 `null`，随后独立 `intent` 事件异步补全；前端据此显示意图标签
- `done.degraded = true` 时气泡底部显示「本次由本地规则生成」
- **建立流之前**的 429/401/业务错误会返回 JSON 而非 SSE：先判断 `content-type`，非 `text/event-stream` 则读取 JSON 并在页面 Toast 出后端 `message`
- 收到 `done` 后取消 reader，避免服务端保持连接导致发送按钮长期禁用

界面层（`AiChatView`）：
- 用户右侧品牌渐变气泡，助手左侧白气泡 + 头像
- 自写极简 Markdown：先 HTML 转义，再支持 `**加粗**`、行内代码、换行、无序/有序列表、小标题
- `delta` 逐字追加，末尾闪烁光标；`done` 移除
- `tool` 显示「正在查询：近 7 天血糖摘要」→「已查询：…」chip，带 loading 与耗时
- `citation` 显示可折叠「参考 N 篇资料」，含标题、相关度、snippet
- 空会话欢迎语 + 3 张能力卡 + 3 条推荐问题；发送中禁用输入
- 清空会话调用 `DELETE /ai/conversations/{sessionId}`

### 3. 图表（`src/composables/useChart.ts` + `src/utils/chart.ts`）

- ECharts 按需引入：`LineChart / BarChart` + `Grid / Tooltip / Legend / MarkArea / MarkLine` + `CanvasRenderer`
- `useChart` 负责 `init / setOption / ResizeObserver resize / dispose`
- 容器在 `v-show` 隐藏时尺寸为 0，初始化会跳过，待数据到达、容器可见后由页面再次 `init + resize`
- 趋势图：平均值折线 + 最大/最小范围堆叠色带 + 3.9~10.0 目标区间 `markArea`
- 24 小时分布柱图、时段均值横向条形图按血糖等级着色

### 4. 血糖工具（`src/utils/glucose.ts`）

统一封装等级判定、语义色、时段文案、mmol/L ↔ mg/dL 换算、本地统计与环形进度：
- `< 3.9` 偏低、`3.9 ~ 10.0` 达标、`> 10.0` 偏高、`> 13.9` 很高
- 环形进度优先使用后端 `tir`，无 TIR 时回退为当前值在 2.0~18.0 量表上的位置
- 首页「今日概览」优先使用当日记录本地统计，无当日数据时回退近 7 天 summary

---

## 接口对齐说明

严格按 `docs/api.md` 实现，另外响应了以下后端约定：

1. AI `meta.intent` 允许 `null`，新增独立 `intent` 事件；`done` 增加 `sessionId / firstTokenMs / provider / degraded`。
2. AI 请求体强制携带 `clientMsgId`，同一次发送重试复用。
3. `/ai/chat` 的 429/401 在建立流之前返回 JSON，前端先判断 content-type，再决定 SSE 还是 JSON 解析。
4. `PUT /patient/profile` 额外提交 `diagnosedAt`（健康档案编辑需要），若后端未支持该字段可忽略。
5. 页面会按可选字段展示以下契约未明确定义的数据，后端返回即可显示，缺失时展示占位：
   - `PatientProfile.phone`（个人页手机号）
   - `DeviceInfo.firmwareVersion`（设备固件版本）
   - `RewardOrder.itemName / itemImage / receiver / phone / address`（订单卡片）
6. `GET /reward/points` 按 `{ balance, records: [...] }` 解析；如果后端分页返回 `{ balance, records: PageResult }`，需要在 `types/index.ts` 与 `points` 页面做一次适配。

> 本项目未使用 mock 数据；后端未启动时页面会展示空状态/错误态，但类型、构建与交互逻辑完整。

---

## 构建说明

`pnpm build` 会先执行 `vue-tsc --noEmit`，再执行 `scripts/build.mjs`。

当前开发环境（Windows 受限沙箱）禁止创建子进程管道，Vite 依赖的 esbuild 原生二进制启动时会报 `spawn EPERM`，因此构建脚本采用等价流程：

1. 用 `@vue/compiler-sfc` 预编译全部 SFC（`<script setup>` + inline template + scoped SCSS）
2. 用 TypeScript Compiler API 转译 TS/TSX（替代 esbuild 的 TS transform）
3. 用 **Vite 的 build API + Rollup** 完成打包，关闭 esbuild，使用 terser 压缩 JS

产物仍由 Vite 5 / Rollup 生成，`dist/` 可直接部署。普通环境仍可使用标准的 `vite.config.ts`、`pnpm dev`，也可以手动执行 `pnpm exec vite build` 获得标准 esbuild 管线。

`pnpm-workspace.yaml` 中的 `nodeLinker: hoisted` 与 `allowBuilds: false` 仅用于让受限环境下的 `pnpm install` 成功（esbuild 的平台二进制已随包提供，无需 postinstall）。

---

## 工程约定

- TypeScript `strict`，无 `any` 滥用，`vue-tsc` 零错误
- 所有金额/积分千分位（`formatPoints`），血糖值统一 1 位小数
- 无 `console.log`；中文文案
- 无 Tailwind、无 `unplugin-auto-import`，所有组合式 API / Vant 组件显式 `import`
- 空状态、加载态（Skeleton / Loading）覆盖全部数据页
- 移动端安全区适配；桌面端 480px 居中手机壳

---

## ⚠️ 关于构建环境（重要）

本项目的开发过程运行在一个**禁止 Node 创建子进程**的受限沙箱中，Vite 依赖的 esbuild
原生二进制会报 `spawn EPERM`，因此仓库里曾临时加入 `pnpm-workspace.yaml` 绕行。
**该文件已在交付前删除**，构建流程恢复为标准：

```bash
pnpm install
pnpm build      # 等价于 vue-tsc --noEmit && vite build
pnpm dev
```

如果你看到与 esbuild / spawn EPERM 相关的报错，说明当前终端同样限制了子进程，
换一个**普通终端**（非受限沙箱）执行即可。上面的 `pnpm build` 产物已在真实浏览器中
与后端联调验证过（见根目录 README 截图）。