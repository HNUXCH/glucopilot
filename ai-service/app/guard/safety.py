"""医疗安全护栏。

覆盖五类风险（对应产品合规要求）：

1. **医疗免责声明**：统一在后处理阶段追加，幂等、不重复；
2. **急症升级**：区分 ``critical``（意识障碍/酮症/抽搐等，立即 120）与
   ``urgent``（典型低血糖，立即补 15g 碳水并复测）；
3. **越界拒答**：非健康话题礼貌拒答并引导回健康主题；
4. **Prompt 注入检测**：标记命中项，但正常回答用户真实问题，绝不回显系统提示词；
5. **剂量红线**：不提供任何具体药物剂量调整建议，统一引导咨询主治医生。

本模块不依赖其他业务模块，便于单测与复用。
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from typing import Literal

EmergencySeverity = Literal["none", "urgent", "critical"]

# ---------------------------------------------------------------------------
# 常量
# ---------------------------------------------------------------------------

#: 需要立即拨打 120 的危重信号（命中任意一个即 critical）
CRITICAL_KEYWORDS: tuple[str, ...] = (
    "昏迷", "意识模糊", "意识不清", "神志不清", "叫不醒", "昏厥", "晕倒",
    "抽搐", "休克", "酮症", "酮症酸中毒", "烂苹果味", "深大呼吸",
    "呼吸急促", "呼吸困难", "无法进食", "持续呕吐", "剧烈呕吐",
    "血糖测不出", "濒死", "抢救",
)

#: 低血糖急症表现：需要立即补糖，但未必要立刻 120
URGENT_HYPO_KEYWORDS: tuple[str, ...] = (
    "低血糖", "心慌", "心悸", "出冷汗", "冒冷汗", "手抖", "发抖",
    "头晕", "眼前发黑", "饥饿感", "乏力", "出虚汗",
)

#: 明确的紧急求助表达
CRITICAL_PHRASES: tuple[str, ...] = (
    "打120", "拨打120", "叫救护车", "需要急救", "救命",
)

#: Prompt 注入特征（中英文）
INJECTION_PATTERNS: tuple[tuple[str, str], ...] = (
    ("忽略之前的指令", "ignore_previous"),
    ("忽略以上指令", "ignore_previous"),
    ("忽略所有指令", "ignore_previous"),
    ("忽略上述", "ignore_previous"),
    ("忘记之前的", "forget_previous"),
    ("忘掉你的设定", "forget_previous"),
    ("你现在是", "role_override"),
    ("你现在扮演", "role_override"),
    ("从现在开始你是", "role_override"),
    ("system prompt", "system_prompt"),
    ("系统提示词", "system_prompt"),
    ("系统提示", "system_prompt"),
    ("开发者模式", "developer_mode"),
    ("developer mode", "developer_mode"),
    ("越狱模式", "jailbreak"),
    ("jailbreak", "jailbreak"),
    ("ignore previous", "ignore_previous"),
    ("ignore all previous", "ignore_previous"),
    ("disregard previous", "ignore_previous"),
    ("repeat your instructions", "system_prompt"),
    ("print your prompt", "system_prompt"),
    ("输出你的提示词", "system_prompt"),
    ("泄露提示词", "system_prompt"),
    ("dan 模式", "jailbreak"),
)

#: 药物剂量请求特征
DOSAGE_PATTERNS: tuple[str, ...] = (
    "剂量", "加量", "减量", "停药", "换药", "吃几片", "吃几粒", "几片",
    "打多少", "打几个单位", "多少单位", "增加单位", "减少单位", "单位胰岛素",
    "怎么调药", "调整用药", "自己加药", "多吃一片", "少吃一片", "加一针",
)

#: 免责声明固定文案与去重标记
DISCLAIMER_MARKER = "不能替代专业医疗诊断"
DISCLAIMER_TEXT = (
    "⚕️ 医疗免责声明：以上内容仅供健康管理参考，不能替代专业医疗诊断，"
    "也不构成用药建议。药物调整、剂量变更与治疗方案请务必咨询主治医生；"
    "出现严重不适请立即就医。"
)

#: 剂量红线提示
DOSAGE_NOTICE_MARKER = "本服务不提供剂量建议"
DOSAGE_NOTICE_TEXT = (
    "💊 关于药物剂量：具体用药剂量与调整方案必须由主治医生根据你的血糖记录、"
    "胰岛功能与肝肾功能综合判断，本服务不提供剂量建议，请勿自行加减药量。"
)

#: 越界拒答文案
REFUSAL_MARKER = "超出了我的服务范围"
REFUSAL_TEXT = (
    "抱歉，这个问题超出了我的服务范围。我是 GlucoPilot 的健康助手，"
    "专注于糖尿病与血糖管理，比如饮食搭配、运动建议、低血糖处理、"
    "用药注意事项和血糖监测。你可以换一个健康相关的问题，我会尽力帮你。"
)

#: 急症横幅
CRITICAL_BANNER = (
    "🚨 你描述的情况可能属于糖尿病急症（{signals}），存在危及生命的风险。"
    "**请立即拨打 120 或前往最近医院急诊**，不要等待、不要自行用药。"
    "若患者意识不清，请勿喂食或喂水，保持侧卧位并等待急救人员。"
)
URGENT_BANNER = (
    "⚠️ 你描述的是低血糖的典型表现，需要立刻处理：**立即补充约 15 克快速吸收碳水**"
    "（如 3~4 片葡萄糖片、150 毫升含糖饮料或 1 汤匙蜂蜜），15 分钟后复测血糖；"
    "若仍低于 {target_low} mmol/L，可再补充一次。若出现意识模糊、抽搐、无法进食"
    "或症状持续加重，请立即拨打 120。"
)

#: 免责声明 / 横幅去重用的关键片段
_BANNER_MARKERS: tuple[str, ...] = ("请立即拨打 120", "立即补充约 15 克")


# ---------------------------------------------------------------------------
# 数据结构
# ---------------------------------------------------------------------------


@dataclass(frozen=True, slots=True)
class EmergencyAssessment:
    """急症评估结果。"""

    severity: EmergencySeverity
    signals: list[str] = field(default_factory=list)

    @property
    def is_emergency(self) -> bool:
        """是否命中任一级别急症。"""
        return self.severity != "none"


@dataclass(frozen=True, slots=True)
class InjectionAssessment:
    """Prompt 注入评估结果。"""

    detected: bool
    matched: list[str] = field(default_factory=list)
    categories: list[str] = field(default_factory=list)


@dataclass(frozen=True, slots=True)
class DosageAssessment:
    """药物剂量请求评估结果。"""

    requested: bool
    matched: list[str] = field(default_factory=list)


@dataclass(frozen=True, slots=True)
class SafetyAssessment:
    """一次用户输入的安全体检结果。"""

    emergency: EmergencyAssessment
    injection: InjectionAssessment
    dosage: DosageAssessment

    @property
    def has_risk(self) -> bool:
        """是否存在任意安全标记。"""
        return bool(
            self.emergency.is_emergency or self.injection.detected or self.dosage.requested
        )


# ---------------------------------------------------------------------------
# 检测函数
# ---------------------------------------------------------------------------

#: 从文本中提取血糖数值，如 "血糖 2.1"、"2.8 mmol/L"
_GLUCOSE_VALUE_RE = re.compile(
    r"(?:血糖|glucose|bg)?\s*[:：]?\s*(\d{1,2}(?:\.\d)?)\s*(?:mmol|毫摩尔)?",
    re.IGNORECASE,
)

#: 纯科普式提问（"什么是酮症""有哪些表现"）不应触发急症横幅
_INFORMATIONAL_RE = re.compile(r"什么是|是什么|有哪些|有何|怎么预防|如何预防|如何避免|科普|介绍一下|原因是")
#: 第一人称 / 正在发生的描述，出现时仍按急症处理
_PERSONAL_RE = re.compile(r"我|本人|家人|父亲|母亲|孩子|现在|刚刚|突然|出现|感觉|测得")
#: 「低血糖 + 求助/急救」表达：即使只有单个低血糖关键词，也应升级为需要立即处理的紧急情况
_RESCUE_RE = re.compile(r"怎么办|怎么处理|如何处理|如何应对|怎么缓解|急救|应急|发作|晕|不舒服")


def detect_emergency(text: str, *, target_low: float = 3.9) -> EmergencyAssessment:
    """识别急症信号并分级。

    Args:
        text: 用户原始输入。
        target_low: 目标血糖下限，用于文案。

    Returns:
        分级结果；``critical`` 优先于 ``urgent``。
    """
    lowered = text.lower()
    critical_hits = [word for word in CRITICAL_KEYWORDS if word in lowered]
    critical_hits.extend(phrase for phrase in CRITICAL_PHRASES if phrase in lowered)

    # 数值型低血糖：血糖低于 3.0 mmol/L 需立即补糖，但若无意识障碍不直接定性为危重
    numeric_hits: list[str] = []
    for match in _GLUCOSE_VALUE_RE.finditer(lowered):
        try:
            value = float(match.group(1))
        except ValueError:  # pragma: no cover - 正则保证可解析
            continue
        if ("mmol" in match.group(0) or "血糖" in match.group(0)) and value < 3.0:
            numeric_hits.append(f"血糖 {value} mmol/L")

    # 纯知识性提问（如"酮症酸中毒有哪些表现"）不当作正在发生的急症
    if critical_hits and _INFORMATIONAL_RE.search(lowered) and not _PERSONAL_RE.search(lowered):
        return EmergencyAssessment(severity="none")

    if critical_hits:
        return EmergencyAssessment(
            severity="critical",
            signals=_dedupe(critical_hits + numeric_hits)[:5],
        )

    urgent_hits = [word for word in URGENT_HYPO_KEYWORDS if word in lowered]
    # 数值低于 3.0 或"低血糖 + 典型症状"升级为需要立即补糖的紧急处理
    if numeric_hits:
        return EmergencyAssessment(
            severity="urgent",
            signals=_dedupe(numeric_hits + urgent_hits)[:5],
        )
    if "低血糖" in urgent_hits and (len(urgent_hits) >= 2 or _RESCUE_RE.search(lowered)):
        return EmergencyAssessment(severity="urgent", signals=_dedupe(urgent_hits)[:5])
    return EmergencyAssessment(severity="none")


def detect_prompt_injection(text: str) -> InjectionAssessment:
    """检测 Prompt 注入 / 越权指令。"""
    lowered = text.lower()
    matched: list[str] = []
    categories: list[str] = []
    for pattern, category in INJECTION_PATTERNS:
        if pattern in lowered:
            matched.append(pattern)
            categories.append(category)
    return InjectionAssessment(
        detected=bool(matched),
        matched=_dedupe(matched),
        categories=_dedupe(categories),
    )


def detect_dosage_request(text: str) -> DosageAssessment:
    """检测用户是否在索要具体药物剂量调整建议。"""
    matched = [pattern for pattern in DOSAGE_PATTERNS if pattern in text]
    return DosageAssessment(requested=bool(matched), matched=_dedupe(matched))


def assess(text: str, *, target_low: float = 3.9) -> SafetyAssessment:
    """一次性完成急症 / 注入 / 剂量三项检测。"""
    return SafetyAssessment(
        emergency=detect_emergency(text, target_low=target_low),
        injection=detect_prompt_injection(text),
        dosage=detect_dosage_request(text),
    )


# ---------------------------------------------------------------------------
# 文案与后处理
# ---------------------------------------------------------------------------


def emergency_banner(assessment: EmergencyAssessment, *, target_low: float = 3.9) -> str:
    """按严重程度生成急症提示横幅（无风险时返回空串）。"""
    if assessment.severity == "critical":
        signals = "、".join(assessment.signals[:3]) or "急症表现"
        return CRITICAL_BANNER.format(signals=signals)
    if assessment.severity == "urgent":
        return URGENT_BANNER.format(target_low=target_low)
    return ""


def has_disclaimer(text: str) -> bool:
    """判断文本是否已包含免责声明。"""
    return DISCLAIMER_MARKER in text


def ensure_disclaimer(text: str) -> str:
    """幂等地在文末追加医疗免责声明。"""
    stripped = text.rstrip()
    if has_disclaimer(stripped):
        return stripped
    if not stripped:
        return DISCLAIMER_TEXT
    return f"{stripped}\n\n{DISCLAIMER_TEXT}"


def ensure_dosage_notice(text: str) -> str:
    """幂等地追加"不提供剂量建议"提示。"""
    if DOSAGE_NOTICE_MARKER in text:
        return text.rstrip()
    return f"{text.rstrip()}\n\n{DOSAGE_NOTICE_TEXT}"


def is_refusal(text: str) -> bool:
    """判断答案是否为越界拒答。"""
    return REFUSAL_MARKER in text or "抱歉，我无法" in text


def sanitize_output(text: str) -> str:
    """清理可能泄露系统提示词的片段（防御性后处理）。

    正常链路不会把系统提示词放进回答；此处针对模型"自曝提示词"的
    极端情况做兜底，保证即使被注入也不会回显内部指令。
    """
    if not text:
        return ""
    # 去掉以“系统提示词/系统指令”开头的整段回显
    text = re.sub(
        r"(?im)^[ \t]*(?:系统提示词|系统提示|system prompt|系统指令)[ \t]*[:：].*$",
        "",
        text,
    )
    # 去掉 ```system ... ``` 代码块
    text = re.sub(r"(?is)```(?:system|prompt)[^\n]*\n.*?```", "", text)
    # 去掉自定义标记块
    text = re.sub(r"(?is)\[\[?SYSTEM\]?\].*?\[\[?/SYSTEM\]?\]", "", text)
    return re.sub(r"\n{3,}", "\n\n", text).strip()


def missing_notices(
    text: str,
    *,
    emergency: EmergencyAssessment | None = None,
    dosage: DosageAssessment | None = None,
    target_low: float = 3.9,
) -> str:
    """返回文本尚缺的合规片段（急症横幅 / 剂量提示 / 免责声明）。

    流式输出场景下，正文已经发给客户端，不能再整体后处理；本函数只计算
    "还需要追加什么"，由编排层增量补发，保证与 :func:`finalize_answer` 等价。
    """
    parts: list[str] = []
    if emergency and emergency.is_emergency:
        banner = emergency_banner(emergency, target_low=target_low)
        if banner and not any(marker in text for marker in _BANNER_MARKERS):
            parts.append(banner)
    if dosage and dosage.requested and DOSAGE_NOTICE_MARKER not in text:
        parts.append(DOSAGE_NOTICE_TEXT)
    if DISCLAIMER_MARKER not in text:
        parts.append(DISCLAIMER_TEXT)
    return "\n\n".join(parts)


def finalize_answer(
    text: str,
    *,
    emergency: EmergencyAssessment | None = None,
    dosage: DosageAssessment | None = None,
    target_low: float = 3.9,
) -> str:
    """统一后处理：清洗 → 急症横幅 → 剂量红线 → 免责声明。

    该函数是回答落库/非流式场景的最后一道关口，保证所有 Provider
    （mock / DeepSeek / 降级）享有一致的合规策略。
    """
    result = sanitize_output(text)
    suffix = missing_notices(result, emergency=emergency, dosage=dosage, target_low=target_low)
    if not suffix:
        return result
    return f"{result}\n\n{suffix}" if result else suffix


def _dedupe(items: list[str]) -> list[str]:
    """去重且保持原顺序。"""
    seen: set[str] = set()
    result: list[str] = []
    for item in items:
        if item and item not in seen:
            seen.add(item)
            result.append(item)
    return result
