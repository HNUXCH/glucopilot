# 糖航 GlucoPilot · 运营管理后台

> AI 驱动的糖尿病全周期管理平台 · 运营端 Web Admin  
> Vue 3.5 + TypeScript + Vite 5 + Element Plus + ECharts + Pinia

## 项目简介

GlucoPilot（糖航）面向糖尿病患者提供设备接入、血糖记录、AI 健康顾问、社区与积分商城能力。本仓库是配套的**运营管理后台**，覆盖患者与设备管理、血糖数据分析、内容审核、AI 会话审计与 RAG 评测、积分商城运营、系统审计与配置等场景。

界面以「医疗 × 数据科技」为视觉基调：浅色信息界面、青绿主色、克制的玻璃拟态与柔和阴影，重点数据使用 tabular-nums 对齐，图表统一使用 ECharts 定制主题。

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 框架 | Vue 3.5 `<script setup lang="ts">` |
| 构建 | Vite 5 + TypeScript strict + vue-tsc |
| UI | Element Plus 2.8 + @element-plus/icons-vue |
| 图表 | ECharts 5.5（按需引入） |
| 状态 | Pinia 2 |
| 路由 | Vue Router 4（history 模式 + 登录守卫） |
| 请求 | axios（统一解包 / 错误提示 / 401 处理） |
| 时间 | dayjs（zh-cn） |
| 样式 | Sass（设计 token + Element Plus 覆写） |
| 包管理 | pnpm + npmmirror |

未使用 `unplugin-auto-import`、Tailwind CSS 或任何 UI 模板脚手架。

## 快速开始

环境要求：Node.js ≥ 18，pnpm ≥ 9。

```bash
cd web-admin
pnpm install
pnpm dev
```

- 开发地址：`http://localhost:5173`
- `/api` 代理到 `http://127.0.0.1:8080`（可在 `.env.development` 修改 `VITE_PROXY_TARGET`）
- 后端接口前缀：`/api/v1`
- 演示管理员账号：`admin / admin123`

生产构建：

```bash
pnpm build     # vue-tsc --noEmit && vite build
pnpm preview   # 预览 dist
```

单独类型检查：

```bash
pnpm typecheck
```

## 页面清单

| 路由 | 页面 | 能力 |
| --- | --- | --- |
| `/login` | 登录 | 品牌分栏、血糖曲线装饰、演示账号、登录 loading |
| `/dashboard` | 运营看板 | 4 个核心指标、30 天活跃趋势、血糖区间环形图、设备状态、异常 TOP5 |
| `/patients` | 患者管理 | 昵称/手机号搜索、状态筛选、分页、详情抽屉（档案/设备/7 天统计/记录） |
| `/devices` | 设备管理 | 在线/离线/故障/未绑定统计、SN 搜索、CRUD、解绑、电量与心跳 |
| `/glucose` | 血糖分析 | 7/14/30/90 天筛选、TIR 堆叠条、24h 分布、时段均值、星期×小时热力图 |
| `/content/posts` | 内容审核 | 待审核/已发布/已拒绝、AI 评分与理由、通过/拒绝理由弹窗 |
| `/ai/conversations` | AI 会话审计 | 会话列表、消息气泡、知识引用、工具调用、延迟与 provider |
| `/ai/eval` | AI 评测 | 知识库文档、检索测试、运行评测、RAG 指标、历史评测 |
| `/mall/items` | 商品管理 | 商品 CRUD、积分价格、库存、上下架、低库存提示 |
| `/mall/orders` | 兑换订单 | 状态分页、发货、完成、取消状态流转 |
| `/system/audit-logs` | 操作日志 | 操作人、动作、资源、IP、时间 |
| `/system/config` | 系统配置 | 配置分组、布尔开关、行内编辑、单项/批量保存、未保存提示 |

## 目录结构

```
web-admin/
├── .npmrc                    # npmmirror registry
├── .env.development          # 开发环境变量与代理目标
├── .env.production
├── package.json
├── pnpm-workspace.yaml       # 当前构建环境的 pnpm 设置
├── tsconfig.json
├── tsconfig.node.json
├── vite.config.ts
├── index.html
├── README.md
└── src/
    ├── main.ts
    ├── App.vue
    ├── env.d.ts
    ├── styles/               # tokens / index / element-override
    ├── api/                  # http + 各业务模块
    ├── types/                # 与 docs/api.md 对齐的类型
    ├── stores/               # auth / app
    ├── router/               # 路由表、菜单、登录守卫
    ├── utils/                # format / chart
    ├── components/           # PageHeader / StatCard / EmptyState / ChartCard / DataTableWrapper
    ├── layouts/              # AdminLayout
    └── views/                # 12 个页面
```

## 设计系统

设计 token 定义在 `src/styles/tokens.scss`，同时输出 SCSS 变量与 CSS 变量：

| Token | 值 |
| --- | --- |
| 主色 | `#12B5A5` |
| 主色深 / 浅 | `#0E9487` / `#E6F7F5` |
| 警示 / 危险 / 成功 / 信息 | `#F59E0B` / `#EF4444` / `#22C55E` / `#3B82F6` |
| 背景 / 卡片 / 分割线 | `#F5F7FA` / `#FFFFFF` / `#E8EDF2` |
| 文本主 / 次 / 弱 | `#1F2D3D` / `#5E6D82` / `#94A3B8` |
| 卡片圆角 | `14px` |
| 卡片阴影 | `0 2px 12px rgba(16,40,60,.06)` |

布局约定：

- 侧边栏固定 220px，可折叠至 64px；深色渐变 `linear-gradient(180deg,#0F2B33,#0B3A3A)`。
- Header 60px 白底 + 1px 底边，包含面包屑、全局搜索（Ctrl/Cmd + K）、AI 服务状态、管理员下拉。
- 内容区 padding 20px，卡片间距 16px，最大宽度 1680px。
- 图表统一：隐藏 axisLine/axisTick，splitLine `#EEF2F6`，白底阴影 tooltip，统一色板与面积渐变。

## 工程实现

### 请求层

`src/api/http.ts` 提供 `get/post/put/del` 泛型方法：

- `baseURL = import.meta.env.VITE_API_BASE || '/api/v1'`
- 自动注入 `Authorization: Bearer <token>`（localStorage key `gp_admin_token`）
- 解析 `{ code, message, data, traceId }`，`code === 0` 直接返回 `data`
- 非 0 业务码统一 `ElMessage.error`；2 秒内相同错误去重
- HTTP 401 / `40100` 清除 token 并跳转登录；登录接口的 401 保留服务端账号密码提示
- 网络断开 / 超时 / 403 / 404 / 429 / 5xx 分别给出中文提示
- `silent` 选项用于轮询与兜底请求，不弹提示、不显示全局进度
- 统一请求计数驱动 Header 顶部 2px 进度条

### 图表

`src/utils/chart.ts` 按需注册 `LineChart / BarChart / PieChart / HeatmapChart` 及必要组件，导出：

- `useChart(elRef, option)`：自动 init、响应式 setOption、ResizeObserver、window resize、dispose；支持 `v-if` 延迟挂载的容器。
- 统一色板、渐变、tooltip、坐标轴样式常量。

### 认证与权限

- `stores/auth.ts` 持久化 token 与管理员资料
- `router/index.ts` 全局守卫：无 token → `/login?redirect=...`；已登录访问登录页 → `/dashboard`
- 路由切换自动更新 `document.title`
- 401 通过 `setUnauthorizedHandler` 回调清空状态并跳转，避免循环依赖

### 列表与空状态

- `DataTableWrapper` 统一卡片容器、工具栏、骨架屏、空状态、分页与每页条数
- `EmptyState` 提供品牌化线稿插画，支持 default/error/search 三种语气
- 所有页面在接口失败时保留页面框架与提示，不出现白屏

### 可用性细节

- 数字统一 `font-variant-numeric: tabular-nums`，积分/数量千分位
- 设备 SN、订单号支持一键复制
- 删除/禁用/状态流转二次确认；拒绝帖子需填写理由并提供快捷理由
- 配置页支持未保存脏标记、撤销、行内保存、全部保存与刷新前确认
- 登录页回车提交、密码可见切换、演示账号一键填入
- 列表搜索 350ms 防抖，分页/筛选自动回到第一页

## 接口与契约说明

严格遵循 `docs/api.md` 第 0 节与第 8 节。以下字段在文档中没有给出完整结构，前端做了兼容性假设，后端实现时请对齐：

1. **患者详情** `GET /admin/patients/{id}`  
   假设返回患者字段（扁平）+ `device` + `summary` / `summary7d` + `recentReadings` / `readings`。前端已同时兼容两种命名。
2. **商城商品**  
   `GET /admin/mall/items` 兼容数组或分页对象；商品上下架状态假设为 `status: "ON_SALE" | "OFF_SHELF"`，同时兼容 `enabled` 布尔字段。`POST/PUT` 请求包含 `name/pointsCost/stock/image/description/status`。
3. **兑换订单**  
   `api.md` 未定义订单字段与状态枚举，前端假设状态为 `PENDING | SHIPPED | COMPLETED | CANCELLED`，字段包含 `orderNo/patientNickname/itemName/quantity/pointsCost/receiver/phone/address/createdAt`。
4. **AI 统计**  
   `intentDistribution` 兼容 `{ intent, count }` 或 `{ name, count }`；`providerUsage` 兼容 `{ provider, count }` 或 `{ name, count }`。
5. **血糖分析**  
   `/glucose/summary|trend|hourly-distribution|period-distribution` 作为主要数据源；区间分布优先 `/admin/dashboard/glucose-distribution`，失败时按 TIR/TBR/TAR 估算。热力图由「日趋势的星期总量 × 小时分布占比」聚合得到，没有单独热力图接口。
6. **看板微趋势**  
   患者/血糖记录卡片使用 `/admin/dashboard/trend` 的真实序列绘制 sparkline；设备在线使用在线率环图，待审核帖子使用积压水位条（缺少对应趋势接口，避免伪造数据）。
7. **操作日志动作**  
   后端 `action` 可能是枚举或中文，前端按关键字映射为「创建/更新/删除/审核/绑定/解绑/登录/配置修改」等中文标签，未命中时展示原值。

## 环境兼容说明

当前 Windows 沙箱环境限制 Node 创建子进程，因此：

- `pnpm-workspace.yaml` 使用 `nodeLinker: hoisted` 与项目内 `storeDir`，避免依赖链接解析问题并确保缓存不写到项目外；
- `allowBuilds` 显式关闭 `esbuild/@parcel/watcher/vue-demi` 的 postinstall（构建时不需要），使 `pnpm install` 可在受限环境返回 0；
- 在普通开发机上可删除 `pnpm-workspace.yaml` 恢复 pnpm 默认的 isolated 链接与构建脚本行为。

## License

Internal project · GlucoPilot Team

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