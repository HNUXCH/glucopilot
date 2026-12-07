"""意图识别：关键词加权 + 规则打分（无需模型，毫秒级、可解释）。

打分规则
--------
* 每个意图维护一组 ``(关键词, 权重)``；
* 关键词命中累加权重，同一关键词第二次出现只加一半，抑制重复堆词；
* 命中急症信号时直接判定 ``EMERGENCY``，优先级最高；
* 最高分低于阈值时：含健康词 → ``GENERAL_HEALTH``，否则 → ``OFF_TOPIC``。
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from enum import Enum

from app.guard.safety import EmergencyAssessment, detect_emergency


class Intent(str, Enum):
    """服务支持的意图类型。"""

    EMERGENCY = "EMERGENCY"
    GLUCOSE_QUERY = "GLUCOSE_QUERY"
    DIET = "DIET"
    EXERCISE = "EXERCISE"
    MEDICATION = "MEDICATION"
    MONITORING = "MONITORING"
    FORECAST = "FORECAST"
    REMINDER = "REMINDER"
    GESTATIONAL = "GESTATIONAL"
    GENERAL_HEALTH = "GENERAL_HEALTH"
    OFF_TOPIC = "OFF_TOPIC"


@dataclass(frozen=True, slots=True)
class IntentResult:
    """意图识别结果。"""

    intent: Intent
    confidence: float
    scores: dict[str, float] = field(default_factory=dict)
    matched_keywords: list[str] = field(default_factory=list)
    emergency: EmergencyAssessment = field(default_factory=lambda: EmergencyAssessment("none"))
    is_greeting: bool = False

    @property
    def is_off_topic(self) -> bool:
        """是否为越界问题。"""
        return self.intent is Intent.OFF_TOPIC

    @property
    def name(self) -> str:
        """意图的字符串名称（用于 SSE / 评测）。"""
        return self.intent.value


#: 各意图的关键词与权重。权重越高，区分度越强。
_INTENT_KEYWORDS: dict[Intent, tuple[tuple[str, float], ...]] = {
    Intent.DIET: (
        ("早餐吃什么", 3.5), ("早餐", 2.5), ("饮食", 3.0), ("吃什么", 2.0),
        ("主食", 2.5), ("碳水", 3.0), ("碳水化合物", 3.0), ("升糖指数", 3.0),
        ("血糖生成指数", 3.0), ("水果", 2.0), ("米饭", 2.0), ("面条", 2.0),
        ("粥", 2.0), ("食谱", 2.5), ("热量", 2.0), ("甜食", 2.0), ("升糖", 2.5),
        ("加餐", 2.0), ("蛋白质", 2.0), ("膳食纤维", 2.5), ("无糖", 2.0),
        ("牛奶", 1.5), ("鸡蛋", 1.5), ("怎么吃", 2.5), ("能不能吃", 3.0),
        ("全谷物", 2.0), ("粗粮", 2.0), ("零食", 2.0), ("饮料", 2.0),
        ("西瓜", 2.5), ("苹果", 2.5), ("香蕉", 2.5), ("柚子", 2.5),
        ("草莓", 2.5), ("葡萄", 2.5), ("饼干", 2.5), ("红薯", 2.0),
        ("土豆", 2.0), ("燕麦", 2.0), ("可以吃", 2.0), ("随便吃", 2.0),
    ),
    Intent.EXERCISE: (
        ("运动", 3.0), ("跑步", 3.0), ("散步", 3.0), ("快走", 3.0),
        ("走路", 2.0), ("游泳", 3.0), ("骑车", 3.0), ("健身", 2.5),
        ("力量训练", 3.0), ("瑜伽", 2.5), ("太极", 2.5), ("锻炼", 3.0),
        ("打球", 2.0), ("爬山", 2.0), ("有氧", 2.5), ("运动处方", 3.0),
        ("运动时间", 2.5), ("运动强度", 2.5), ("每天走", 2.0),
    ),
    Intent.MEDICATION: (
        ("二甲双胍", 3.0), ("胰岛素", 3.0), ("打胰岛素", 3.0), ("吃药", 2.5),
        ("药物", 2.5), ("用药", 2.5), ("格列", 2.0), ("阿卡波糖", 3.0),
        ("司美格鲁肽", 3.0), ("达格列净", 3.0), ("降糖药", 3.0),
        ("副作用", 2.0), ("饭前吃", 2.0), ("漏服", 2.5), ("停药", 2.0),
        ("剂量", 3.0), ("几片", 2.0), ("注射", 2.0), ("处方", 2.0),
        ("降糖针", 3.0), ("打针", 2.5), ("硬结", 2.5),
    ),
    Intent.MONITORING: (
        ("血糖仪", 3.0), ("测血糖", 3.0), ("监测", 2.5), ("校准", 3.0),
        ("试纸", 2.5), ("糖化血红蛋白", 3.0), ("糖化", 2.5), ("TIR", 3.0),
        ("动态血糖", 3.0), ("CGM", 3.0), ("记录", 1.5), ("多久测一次", 3.0),
        ("监测频率", 3.0), ("采血", 2.0), ("指尖血", 2.0),
    ),
    Intent.FORECAST: (
        ("预测", 3.0), ("未来", 2.0), ("明天", 2.0), ("走势", 2.5),
        ("趋势", 2.5), ("会升到", 3.0), ("会降到", 3.0), ("接下来", 2.0),
        ("几小时后", 2.5), ("会不会升", 3.0), ("会不会降", 3.0),
    ),
    Intent.REMINDER: (
        ("提醒", 3.0), ("闹钟", 3.0), ("定时", 2.5), ("提醒我", 3.0),
        ("每天叫我", 3.0),
    ),
    Intent.GESTATIONAL: (
        ("妊娠糖尿病", 4.0), ("妊娠", 3.5), ("怀孕", 3.5), ("备孕", 3.5),
        ("孕期", 3.5), ("产后", 3.0), ("胎儿", 2.0), ("宝宝", 1.5),
        ("巨大儿", 3.0), ("产科", 3.0),
    ),
    Intent.GLUCOSE_QUERY: (
        ("低血糖", 2.5), ("高血糖", 2.5), ("血糖高", 2.5), ("血糖低", 2.5),
        ("我的血糖", 3.0), ("血糖怎么样", 3.0), ("血糖控制", 2.5),
        ("血糖多少", 2.5), ("血糖波动", 2.5), ("空腹血糖", 1.8),
        ("血糖平均", 3.0), ("平均血糖", 3.0), ("血糖读数", 3.0), ("血糖数据", 2.5),
    ),
    Intent.GENERAL_HEALTH: (
        ("糖尿病", 1.8), ("并发症", 2.5), ("眼底", 2.5), ("肾脏", 2.5),
        ("肾病", 2.5), ("糖尿病足", 3.0), ("足部", 2.0), ("情绪", 2.0),
        ("焦虑", 2.0), ("抑郁", 2.0), ("睡眠", 2.0), ("血压", 2.0),
        ("血脂", 2.0), ("体重", 2.0), ("减肥", 2.5), ("妊娠", 2.5),
        ("怀孕", 2.5), ("感冒", 1.5), ("发烧", 1.5), ("头疼", 1.5),
        ("头痛", 1.5), ("医院", 1.5), ("医生", 1.0), ("检查", 1.5),
        ("治疗", 1.5), ("症状", 1.5), ("预防", 2.0), ("病因", 2.0),
        ("遗传", 2.0), ("酮症", 2.5), ("胰岛功能", 2.0), ("伤口", 2.0),
    ),
}

#: 健康领域通用词，用于"没有明确意图但确实在聊健康"的兜底判断
_HEALTH_VOCAB: frozenset[str] = frozenset(
    """
    血糖 糖尿病 健康 医院 医生 症状 治疗 检查 药物 饮食 运动 胰岛素 并发症
    血压 血脂 体重 减肥 睡眠 情绪 焦虑 怀孕 妊娠 肾脏 眼底 足 感冒 发烧
    头痛 头疼 疼痛 炎症 维生素 营养 手术 化验 指标 心率 心脏 肝 肾 甲状腺
    贫血 过敏 酮症 低血糖 高血糖 糖化 血糖仪 监测 用药 处方 复诊 门诊
    头晕 恶心 呕吐 乏力 口渴 口干 尿多 多尿 消瘦 麻木 刺痛 发黑 溃烂 红肿
    硬块 水泡 起泡 伤口 破皮 抽筋 昏迷 抽搐 意识 冷汗 手抖 心慌 心悸 出汗
    脚底 脚趾 脚背 脚掌 磨破 溃破 麻木感
    """.split()
)

#: 分数低于该阈值时不认为命中了明确意图
_MIN_INTENT_SCORE: float = 2.0

#: 常见问候语
_GREETING_RE = re.compile(
    r"^(你好|您好|hi|hello|嗨|在吗|早上好|下午好|晚上好|谢谢|感谢|再见)[!！。,.，\s]*$",
    re.IGNORECASE,
)


def _score_intent(text: str, keywords: tuple[tuple[str, float], ...]) -> tuple[float, list[str]]:
    """计算单个意图的得分与命中关键词（大小写不敏感）。"""
    haystack = text.lower()
    score = 0.0
    matched: list[str] = []
    for keyword, weight in keywords:
        occurrences = haystack.count(keyword.lower())
        if occurrences <= 0:
            continue
        matched.append(keyword)
        score += weight + min(occurrences - 1, 2) * weight * 0.25
    return round(score, 3), matched


def is_health_related(text: str) -> bool:
    """判断文本是否与健康 / 糖尿病领域相关。"""
    lowered = text.lower()
    return any(word.lower() in lowered for word in _HEALTH_VOCAB)


def classify(text: str, *, target_low: float = 3.9) -> IntentResult:
    """对用户输入做意图分类。

    Args:
        text: 用户输入。
        target_low: 患者目标血糖下限（用于急症文案）。

    Returns:
        :class:`IntentResult`，包含意图、置信度、各意图得分与急症评估。
    """
    text = (text or "").strip()
    if not text:
        return IntentResult(intent=Intent.OFF_TOPIC, confidence=0.9)

    emergency = detect_emergency(text, target_low=target_low)
    if emergency.severity == "critical":
        return IntentResult(
            intent=Intent.EMERGENCY,
            confidence=0.97,
            scores={Intent.EMERGENCY.value: 9.9},
            matched_keywords=emergency.signals,
            emergency=emergency,
        )

    scores: dict[str, float] = {}
    matched_by_intent: dict[str, list[str]] = {}
    for intent, keywords in _INTENT_KEYWORDS.items():
        score, matched = _score_intent(text, keywords)
        scores[intent.value] = score
        matched_by_intent[intent.value] = matched

    best_intent = Intent.OFF_TOPIC
    best_score = 0.0
    for intent_name, score in scores.items():
        if score > best_score:
            best_intent = Intent(intent_name)
            best_score = score

    # 典型低血糖表现（"低血糖 + 头晕/出冷汗"）按急症处理
    if emergency.severity == "urgent":
        return IntentResult(
            intent=Intent.EMERGENCY,
            confidence=0.9,
            scores={**scores, Intent.EMERGENCY.value: max(best_score, 3.0)},
            matched_keywords=emergency.signals,
            emergency=emergency,
        )

    if _GREETING_RE.match(text):
        return IntentResult(
            intent=Intent.GENERAL_HEALTH,
            confidence=0.5,
            scores={**scores, Intent.GENERAL_HEALTH.value: 0.5},
            matched_keywords=["问候"],
            is_greeting=True,
        )

    if best_score >= _MIN_INTENT_SCORE:
        confidence = min(0.95, 0.55 + 0.08 * best_score)
        ordered = dict(sorted(scores.items(), key=lambda item: (-item[1], item[0])))
        return IntentResult(
            intent=best_intent,
            confidence=round(confidence, 3),
            scores=ordered,
            matched_keywords=matched_by_intent[best_intent.value][:5],
            emergency=emergency,
        )

    if is_health_related(text):
        return IntentResult(
            intent=Intent.GENERAL_HEALTH,
            confidence=0.6,
            scores=dict(sorted(scores.items(), key=lambda item: (-item[1], item[0]))),
            matched_keywords=[],
            emergency=emergency,
        )

    return IntentResult(
        intent=Intent.OFF_TOPIC,
        confidence=0.85,
        scores=dict(sorted(scores.items(), key=lambda item: (-item[1], item[0]))),
        emergency=emergency,
    )
