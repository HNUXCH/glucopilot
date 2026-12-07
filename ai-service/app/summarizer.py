"""长会话上下文压缩（``POST /v1/summarize``）。

两条实现路径
------------
* **mock / 降级**：抽取式摘要。抽取每条消息的关键句与血糖数值，做第一人称→
  第三人称改写、问句→陈述句压缩、建议句归并、主题去重，最终拼成一段通顺的中文；
* **真实 LLM**：用固定 system prompt 做生成式摘要，失败自动回落到抽取式。

两种路径都保证 ``len(summary) <= max_chars`` 且以句号收尾（空输入除外）。
"""

from __future__ import annotations

import logging
import re
from dataclasses import dataclass, field
from typing import Sequence

from app.llm.base import ChatMessage, LLMProvider
from app.schemas import SummarizeMessage

logger = logging.getLogger("app.summarizer")

#: 中文句子/分句边界
_CLAUSE_SPLIT_RE = re.compile(r"(?<=[。！？；!?;])|\n+")
#: 血糖数值（要求带小数，避免误抓年龄、次数、年份）
_GLUCOSE_RE = re.compile(r"(?<![\d.])(\d{1,2}\.\d)(?:\s*[~～\-—至到]\s*(\d{1,2}\.\d))?")
#: 开场白、礼貌用语
_PREAMBLE_RE = re.compile(
    r"^(?:你好|您好|医生你好|医生您好|请问|想问一下|我想问一下|我想问|麻烦问一下|帮我看看|"
    r"麻烦|医生)[，,。！!\s]*"
)
#: 句首/句末感谢
_LEADING_THANKS_RE = re.compile(r"^(?:谢谢|感谢)(?:你|您)?[，,。！!\s]*")
_THANKS_RE = re.compile(r"(?:谢谢|感谢)(?:你|您)?[。！!]*$")
#: Markdown 列表符号
_BULLET_RE = re.compile(r"^[\s>*\-•·]*(?:\d+[.、)）]\s*)?")
#: 建议类关键词
_ADVICE_KEYWORDS: tuple[str, ...] = (
    "建议", "推荐", "注意", "避免", "不要", "别", "可以", "应", "需要", "尽量",
)
#: 主题词表：用于补全"咨询过什么"
_TOPIC_KEYWORDS: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("饮食搭配", ("早餐", "饮食", "吃什么", "主食", "碳水", "水果", "升糖", "GI", "食谱")),
    ("运动安排", ("运动", "跑步", "散步", "锻炼", "健身", "走路")),
    ("低血糖处理", ("低血糖", "心慌", "出冷汗", "手抖")),
    ("用药情况", ("用药", "药物", "胰岛素", "二甲双胍", "降糖药", "吃药")),
    ("血糖监测", ("监测", "血糖仪", "测血糖", "CGM", "TIR", "糖化")),
    ("复查计划", ("复查", "复诊", "糖化血红蛋白")),
    ("体重管理", ("体重", "减肥", "BMI")),
    ("睡眠情绪", ("睡眠", "焦虑", "情绪", "压力", "失眠")),
    ("并发症筛查", ("眼底", "肾脏", "糖尿病足", "并发症", "足部")),
    ("妊娠管理", ("怀孕", "妊娠", "备孕")),
)


@dataclass(slots=True)
class SummaryResult:
    """摘要结果。"""

    summary: str
    provider: str
    used_llm: bool = False
    degraded: bool = False


@dataclass(slots=True)
class SummarizationService:
    """会话摘要服务：优先真实 LLM，失败/离线时走抽取式。"""

    provider: LLMProvider
    max_transcript_chars: int = 6000
    _logger: logging.Logger = field(default_factory=lambda: logging.getLogger("app.summarizer"))

    async def summarize(self, messages: Sequence[SummarizeMessage], max_chars: int) -> SummaryResult:
        """生成不超过 ``max_chars`` 的中文摘要。"""
        cleaned = [
            SummarizeMessage(role=item.role, content=item.content.strip())
            for item in messages
            if item.content and item.content.strip()
        ]
        if not cleaned:
            return SummaryResult(summary="", provider=self.provider.name)

        if self.provider.supports_llm:
            try:
                text = await self._llm_summary(cleaned, max_chars)
                summary = clamp_summary(text, max_chars)
                if summary:
                    return SummaryResult(summary=summary, provider=self.provider.name, used_llm=True)
                self._logger.warning("LLM 摘要为空，回落到抽取式摘要")
            except Exception as exc:  # noqa: BLE001 - 摘要失败不能影响主流程
                self._logger.warning("LLM 摘要失败，回落到抽取式摘要: %s", exc)
            fallback = extractive_summary(cleaned, max_chars)
            return SummaryResult(
                summary=fallback,
                provider="mock",
                used_llm=False,
                degraded=True,
            )

        return SummaryResult(
            summary=extractive_summary(cleaned, max_chars),
            provider=self.provider.name,
        )

    async def _llm_summary(self, messages: Sequence[SummarizeMessage], max_chars: int) -> str:
        """调用真实 LLM 做生成式摘要。"""
        system = (
            "你是医疗对话摘要助手，请把对话压缩成不超过 "
            f"{max_chars} 字的中文摘要，保留血糖数值、已给出的建议、用户诉求与禁忌。"
            "使用第三人称，只输出摘要正文，不要加引号、标题或解释。"
        )
        transcript_parts: list[str] = []
        total = 0
        for item in reversed(messages):
            role = {"user": "用户", "assistant": "助手", "system": "系统"}.get(item.role, item.role)
            content = item.content.strip()
            if len(content) > 800:
                content = content[:800] + "…"
            line = f"{role}：{content}"
            if total + len(line) > self.max_transcript_chars:
                break
            transcript_parts.append(line)
            total += len(line)
        transcript = "\n".join(reversed(transcript_parts))

        prompt = [ChatMessage(role="system", content=system)]
        prompt.append(ChatMessage(role="user", content=f"请摘要以下对话：\n{transcript}"))
        result = await self.provider.complete(
            prompt,
            temperature=0.2,
            max_tokens=min(1024, max(128, max_chars * 2)),
        )
        return result.content.strip()


def extractive_summary(messages: Sequence[SummarizeMessage], max_chars: int = 400) -> str:
    """抽取式摘要：压缩关键信息并重写为一段第三人称概述。"""
    user_texts = [item.content for item in messages if item.role == "user" and item.content.strip()]
    assistant_texts = [item.content for item in messages if item.role == "assistant" and item.content.strip()]
    if not user_texts and not assistant_texts:
        return ""

    user_clauses: list[str] = []
    for text in user_texts:
        clause = _compress_user_text(text)
        if clause and clause not in user_clauses:
            user_clauses.append(clause)
    user_clauses = user_clauses[:3]

    merged_user = ""
    if user_clauses:
        merged_user = user_clauses[0]
        for clause in user_clauses[1:]:
            merged_user += "；" + clause.removeprefix("用户")

    advice_items = _extract_advice(assistant_texts)[:3]
    glucose_part = _glucose_phrase(messages, merged_user)
    topic_part = _topic_phrase(user_texts, merged_user)

    parts: list[str] = []
    if merged_user:
        parts.append(merged_user)
    if glucose_part:
        parts.append(glucose_part)
    if advice_items:
        parts.append("；".join(advice_items))
    if topic_part:
        parts.append(topic_part)

    if not parts:
        # 只有助手消息：退化为"已就某主题给出建议"；只有问候语时返回空摘要
        if not assistant_texts:
            return ""
        topics = _topic_labels(assistant_texts)
        summary = f"助手已就{'、'.join(topics)}给出建议。" if topics else "助手已给出健康管理建议。"
        return clamp_summary(summary, max_chars)

    summary = "；".join(part.rstrip("。；") for part in parts if part)
    summary = re.sub(r"；{2,}", "；", summary).strip("；")
    if not summary.endswith(("。", "！", "？")):
        summary += "。"
    return clamp_summary(summary, max_chars)


def clamp_summary(text: str, max_chars: int) -> str:
    """把摘要裁剪到 ``max_chars`` 以内，尽量在分句边界断开。"""
    text = re.sub(r"\s+", " ", (text or "")).strip().strip("\"'“”")
    if max_chars <= 0:
        return ""
    if len(text) <= max_chars:
        return text

    window = text[:max_chars]
    cut = max(window.rfind("。"), window.rfind("；"), window.rfind("，"), window.rfind("！"), window.rfind("？"))
    if cut >= int(max_chars * 0.55):
        window = window[:cut]
    window = window.rstrip("，；、,; ")
    if not window:
        return text[:max_chars]
    if len(window) + 1 <= max_chars:
        return window + "。"
    return window[:max_chars]


# ---------------------------------------------------------------------------
# 内部工具
# ---------------------------------------------------------------------------


def _compress_user_text(text: str) -> str:
    """把一条用户消息压缩成第三人称陈述句。"""
    text = re.sub(r"\s+", " ", text).strip()
    text = _PREAMBLE_RE.sub("", text)
    text = _LEADING_THANKS_RE.sub("", text)
    text = _THANKS_RE.sub("", text)
    text = text.replace("我们", "用户").replace("我的", "用户的").replace("我", "用户")
    text = re.sub(r"用户(?=用户)", "", text)

    # 问句 → 陈述句
    text = re.sub(r"(早餐|早饭|午餐|午饭|晚餐|晚饭|加餐)吃什么(?:好|呢|呀)?", r"咨询\1搭配", text)
    text = re.sub(r"吃什么(?:好|呢|呀)?", "咨询饮食搭配", text)
    text = re.sub(r"能不能吃([^，。！？?]{1,10})", r"咨询能否食用\1", text)
    text = re.sub(r"可以吃([^，。！？?]{1,10})吗", r"咨询能否食用\1", text)
    text = re.sub(r"(?:怎么办|咋办|怎么处理)", "咨询处理方法", text)
    text = re.sub(r"怎么(预防|避免)", r"咨询\1方法", text)
    text = re.sub(r"(?:怎么|如何)(?:降糖|降血糖|控制血糖)", "咨询控糖方法", text)
    text = re.sub(r"咨询(?!过)", "咨询过", text)
    # 问号改为分句符，避免同一段里的多个诉求粘连
    text = re.sub(r"[？?]+", "；", text)
    text = re.sub(r"；\s*用户", "；", text)
    text = re.sub(r"；{2,}", "；", text).strip("；，,。 ")

    if not text:
        return ""
    if not text.startswith("用户"):
        text = "用户" + text
    if text == "用户":
        return ""
    if len(text) > 90:
        text = _cut_at_clause(text, 90)
    return text.strip("，,；;。 ")


def _extract_advice(texts: Sequence[str]) -> list[str]:
    """从助手回答中抽取建议句并压缩为"建议…/提醒…"。"""
    items: list[str] = []
    for text in texts:
        for raw in _CLAUSE_SPLIT_RE.split(text):
            clause = _BULLET_RE.sub("", raw or "").replace("**", "").strip()
            if len(clause) < 6 or len(clause) > 80:
                continue
            if not any(keyword in clause for keyword in _ADVICE_KEYWORDS):
                continue
            clause = re.sub(r"^(?:建议|推荐)(?:你|您)?", "", clause)
            clause = re.sub(r"^(?:提醒|注意)[:：]?", "", clause)
            clause = clause.strip("，,；;。 ")
            if len(clause) < 4:
                continue
            verb = "提醒" if clause.startswith(("避免", "不要", "别", "注意")) else "建议"
            clause = re.sub(r"^(?:避免|不要|别|注意)", "", clause).strip()
            item = f"已{verb}{clause}"
            if item not in items and all(item[:8] != existing[:8] for existing in items):
                items.append(item)
            if len(items) >= 4:
                return items
    return items


def _glucose_phrase(messages: Sequence[SummarizeMessage], merged_user: str) -> str:
    """提取血糖数值，生成"血糖 6.8~7.9"补充短语。"""
    values: list[str] = []
    for item in messages:
        for match in _GLUCOSE_RE.finditer(item.content):
            first = match.group(1)
            second = match.group(2)
            try:
                if not 2.0 <= float(first) <= 30.0:
                    continue
            except ValueError:  # pragma: no cover
                continue
            phrase = f"{first}~{second}" if second else first
            if phrase not in values:
                values.append(phrase)
            if len(values) >= 3:
                break
    if not values:
        return ""
    numbers = [number for phrase in values for number in phrase.split("~")]
    if all(number in merged_user for number in numbers):
        return ""
    missing = [value for value in values if not all(number in merged_user for number in value.split("~"))][:3]
    if not missing:
        return ""
    return f"血糖记录 {'、'.join(missing)} mmol/L"


def _topic_phrase(user_texts: Sequence[str], merged_user: str) -> str:
    """补充尚未在用户概述中出现的关注主题。"""
    labels: list[str] = []
    for label, keywords in _TOPIC_KEYWORDS:
        if label in merged_user:
            continue
        # 该主题的任一关键词已出现在用户概述中，说明已被覆盖，不再重复
        if any(keyword.lower() in merged_user.lower() for keyword in keywords):
            continue
        if any(keyword.lower() in "\n".join(user_texts).lower() for keyword in keywords):
            labels.append(label)
    if not labels:
        return ""
    return f"此外关注{'、'.join(labels[:2])}"


def _topic_labels(texts: Sequence[str]) -> list[str]:
    """按主题词表识别文本涉及的主题。"""
    joined = "\n".join(texts)
    labels: list[str] = []
    for label, keywords in _TOPIC_KEYWORDS:
        if any(keyword.lower() in joined.lower() for keyword in keywords):
            labels.append(label)
    return labels


def _cut_at_clause(text: str, limit: int) -> str:
    """在分句边界截断到 ``limit`` 以内。"""
    window = text[:limit]
    index = max(window.rfind("，"), window.rfind("；"), window.rfind("。"), window.rfind("、"))
    if index >= limit // 2:
        return window[:index]
    return window
