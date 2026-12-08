/**
 * GlucoPilot 患者端类型定义
 * 严格对应 docs/api.md（v2）患者端契约，字段命名与后端保持一致。
 */

/* ---------------------------------- 通用 ---------------------------------- */

export interface ApiResponse<T> {
  code: number
  message: string
  data: T
  traceId?: string
}

export interface PageResult<T> {
  records: T[]
  total: number
  page: number
  size: number
  pages: number
}

export interface ListQuery {
  page?: number
  size?: number
}

/* ---------------------------------- 认证 ---------------------------------- */

export interface LoginPayload {
  openId: string
}

export interface LoginResult {
  token: string
  expiresIn: number
  patient: PatientProfile
}

export interface AuthMe {
  principalType: 'PATIENT' | 'ADMIN'
  id: number
  name: string
  role: string
  extra: Record<string, unknown>
}

/* -------------------------------- 个人档案 -------------------------------- */

export type DiabetesType = 'T1' | 'T2' | 'GDM' | 'OTHER'

export interface PatientProfile {
  id: number
  nickname: string
  avatar: string | null
  /** 0 未知 / 1 男 / 2 女 */
  gender: number
  birthYear: number | null
  heightCm: number | null
  weightKg: number | null
  diabetesType: DiabetesType | null
  diagnosedAt: string | null
  targetLow: number
  targetHigh: number
  pointsBalance: number
  city: string | null
  /** 契约未定义，后端若返回则展示 */
  phone?: string | null
}

export interface PatientProfileUpdate {
  nickname?: string
  gender?: number
  birthYear?: number | null
  heightCm?: number | null
  weightKg?: number | null
  diabetesType?: DiabetesType
  /** 契约未列出，前端健康档案编辑会提交，后端若不支持可忽略 */
  diagnosedAt?: string | null
  targetLow?: number
  targetHigh?: number
  city?: string
}

/* --------------------------------- 设备 ---------------------------------- */

export type DeviceStatus = 'ONLINE' | 'OFFLINE' | 'FAULT'

export interface DeviceInfo {
  id: number
  sn: string
  model: string
  battery: number
  status: DeviceStatus
  lastHeartbeatAt: string | null
  /** 契约未定义，后端若返回则展示固件版本 */
  firmwareVersion?: string | null
}

export interface DeviceBindState {
  bound: boolean
  device: DeviceInfo | null
}

/* --------------------------------- 血糖 ---------------------------------- */

export type GlucoseLevel = 'LOW' | 'IN_RANGE' | 'HIGH' | 'VERY_HIGH'

export type GlucosePeriod =
  | 'FASTING'
  | 'BREAKFAST_2H'
  | 'LUNCH_2H'
  | 'DINNER_2H'
  | 'BEDTIME'
  | 'NIGHT'
  | 'RANDOM'

export type ScoreLevel = 'EXCELLENT' | 'GOOD' | 'FAIR' | 'POOR'

export type ReportType = 'WEEK' | 'MONTH'

export type TrendDays = 7 | 14 | 30 | 90

export interface GlucoseReading {
  id: number
  value: number
  measuredAt: string
  period: GlucosePeriod
  level: GlucoseLevel
  source: string
  note: string | null
}

export interface GlucoseReadingCreate {
  value: number
  measuredAt: string
  period: GlucosePeriod
  note?: string
}

export interface GlucoseQuery {
  from?: string
  to?: string
  period?: GlucosePeriod
  page?: number
  size?: number
}

export interface GlucoseSummary {
  days: number
  count: number
  avg: number
  fastingAvg: number
  postprandialAvg: number
  max: number
  min: number
  sd: number
  /** 变异系数，0~1 小数 */
  cv: number
  /** 目标范围内时间，0~1 小数 */
  tir: number
  tbr: number
  tar: number
  gmi: number
  score: number
  scoreLevel: ScoreLevel
}

export interface TrendPoint {
  date: string
  avg: number | null
  fasting: number | null
  postprandial: number | null
  min: number | null
  max: number | null
  count: number
}

export interface HourlyPoint {
  hour: number
  avg: number
  count: number
  highRate: number
}

export interface PeriodPoint {
  period: GlucosePeriod
  avg: number
  count: number
  inRangeRate: number
}

export interface GlucoseReport {
  type: ReportType
  start: string
  end: string
  summary: GlucoseSummary
  highlights: string[]
  risks: string[]
  suggestions: string[]
  generatedBy: 'RULE' | 'LLM'
}

export interface ForecastPoint {
  ts: string
  value: number
  lower: number
  upper: number
}

export interface GlucoseForecast {
  generatedAt: string
  model: string
  points: ForecastPoint[]
  riskOfHypo: number
  riskOfHyper: number
}

/* --------------------------------- 社区 ---------------------------------- */

export interface CommunityAuthor {
  id: number
  nickname: string
  avatar: string | null
}

export interface CommunityPost {
  id: number
  title: string
  content: string
  topic: string
  likeCount: number
  commentCount: number
  liked: boolean
  author: CommunityAuthor
  createdAt: string
  images?: string[] | null
  viewCount?: number
}

export interface CommunityComment {
  id: number
  content: string
  author: CommunityAuthor
  createdAt: string
  parentId?: number | null
  replyTo?: string | null
  replies?: CommunityComment[] | null
}

export interface PostQuery extends ListQuery {
  topic?: string
  sort?: 'latest' | 'hot'
}

export interface PostCreatePayload {
  title: string
  content: string
  topic: string
  images?: string[]
}

export interface PostCreateResult {
  id: number
  status: 'PUBLISHED' | 'PENDING'
  auditReason: string | null
}

export interface LikeResult {
  liked: boolean
  likeCount: number
}

export interface CommentCreatePayload {
  content: string
  parentId?: number
}

export interface TopicStat {
  name: string
  count: number
}

/* -------------------------------- 积分商城 -------------------------------- */

export interface PointsRecord {
  id: number
  changeAmount: number
  balanceAfter: number
  eventType: string
  remark: string
  createdAt: string
}

export interface PointsAccount {
  balance: number
  records: PointsRecord[]
  total?: number
  page?: number
  size?: number
  pages?: number
}

export interface MallItem {
  id: number
  name: string
  pointsCost: number
  stock: number
  image: string | null
  description: string | null
}

export interface ExchangePayload {
  quantity: number
  receiver: string
  phone: string
  address: string
}

export interface ExchangeResult {
  orderNo: string
  pointsCost: number
  balanceAfter: number
}

export type RewardOrderStatus = 'PENDING' | 'SHIPPED' | 'COMPLETED' | 'CANCELLED'

export interface RewardOrder {
  id: number
  orderNo: string
  itemId?: number
  itemName: string
  itemImage?: string | null
  pointsCost: number
  quantity: number
  status: RewardOrderStatus
  receiver?: string | null
  phone?: string | null
  address?: string | null
  createdAt: string
}

/* -------------------------------- 提醒与预警 ------------------------------- */

export interface Reminder {
  id: number
  label: string
  /** HH:mm */
  remindTime: string
  /** 逗号分隔的 ISO 星期，例如 "1,2,3" */
  weekdays: string
  enabled: boolean
}

export interface ReminderPayload {
  label: string
  remindTime: string
  weekdays: string
  enabled?: boolean
}

export type AlertSeverity = 'LOW' | 'MEDIUM' | 'HIGH'
export type AlertStatus = 'NEW' | 'READ' | 'IGNORED'

export interface AlertItem {
  id: number
  alertType: string
  severity: AlertSeverity
  title: string
  message: string
  value: number | null
  status: AlertStatus
  createdAt: string
}

/* -------------------------------- AI 健康顾问 ------------------------------- */

export type AiIntent =
  | 'NUTRITION'
  | 'GLUCOSE_QUERY'
  | 'MEDICATION'
  | 'EXERCISE'
  | 'EMOTION'
  | 'EMERGENCY'
  | 'OUT_OF_SCOPE'
  | 'GENERAL'

export interface AiChatPayload {
  sessionId?: string
  message: string
  /** 前端生成，重试时保持不变，后端用于幂等去重 */
  clientMsgId: string
}

export interface AiMetaEvent {
  sessionId: string
  messageId: number
  /** 首包可能为 null，随后由独立的 intent 事件异步补上 */
  intent: AiIntent | null
  degraded?: boolean
}

export interface AiIntentEvent {
  intent: AiIntent
}

export interface AiToolEvent {
  name: string
  arguments: Record<string, unknown>
  result: unknown
  latencyMs: number
}

export interface AiCitationEvent {
  docId: string
  title: string
  score: number
  snippet: string
}

export interface AiDeltaEvent {
  text: string
}

export interface AiErrorEvent {
  code: string
  message: string
}

export interface AiDoneEvent {
  sessionId?: string
  messageId: number
  promptTokens: number
  completionTokens: number
  latencyMs: number
  /** 首 token 耗时，后端可选返回 */
  firstTokenMs?: number
  provider?: string
  /** 为 true 时表示走了本地规则降级回答 */
  degraded?: boolean
}

export type AiSseEventName = 'meta' | 'intent' | 'tool' | 'citation' | 'delta' | 'done' | 'error'

export interface AiConversation {
  sessionId: string
  title: string
  messageCount: number
  lastMessageAt: string
}

export interface AiHistoryMessage {
  role: 'user' | 'assistant'
  content: string
  createdAt: string
}

/* ------------------------------- 本地视图模型 ------------------------------- */

export interface AiToolTrace {
  id: string
  name: string
  label: string
  status: 'loading' | 'done'
  latencyMs?: number
}

export interface ChatMessage {
  id: string
  role: 'user' | 'assistant'
  content: string
  createdAt: string
  streaming?: boolean
  tools?: AiToolTrace[]
  citations?: AiCitationEvent[]
  error?: string
  stopped?: boolean
  /** assistant 消息对应的请求幂等键，重试时复用 */
  clientMsgId?: string
  intent?: AiIntent | null
  degraded?: boolean
  provider?: string
  latencyMs?: number
  /** 服务端落库后的消息 ID，反馈接口需要它 */
  messageId?: number
  /** 已提交的反馈：1 有用 / -1 没用 */
  feedback?: 1 | -1
}

export interface WeekdayOption {
  value: number
  label: string
}
