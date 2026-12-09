"""离线确定性生成：测试用桩 + 模板化中文回答生成器。

两个东西，用途不同：

- :class:`OfflineStubProvider`：**仅供测试**。运行时工厂拒绝创建它
  （见 ``app/llm/factory.py``），避免线上悄悄给出非模型回答。
- :class:`TemplateComposer`：**兜底引擎**。真实模型调用失败时，编排层回落到它，
  并在响应里标记 ``degraded=true``，让用户与审计都知道这不是模型输出。
"""

from __future__ import annotations

import logging
import re
from typing import Any, AsyncIterator

from app.guard.safety import DOSAGE_NOTICE_TEXT, REFUSAL_TEXT
from app.llm.base import (
    AnswerComposer,
    AnswerContext,
    ChatChunk,
    ChatMessage,
    ChatResult,
    LLMProvider,
    ToolSchema,
    Usage,
)

logger = logging.getLogger("app.llm.offline")

#: 从问题中提取血糖数值（要求带小数点，避免误抓年龄、次数）
_VALUE_RE = re.compile(r"(\d{1,2}\.\d)\s*(?:mmol|毫摩尔)?", re.IGNORECASE)

_INTENT_LABELS: dict[str, str] = {
    "DIET": "饮食营养",
    "EXERCISE": "运动处方",
    "MEDICATION": "用药常识",
    "MONITORING": "血糖监测",
    "GLUCOSE_QUERY": "血糖解读",
    "FORECAST": "血糖趋势",
    "GENERAL_HEALTH": "糖尿病管理",
    "GESTATIONAL": "妊娠期血糖管理",
    "REMINDER": "监测提醒",
}

_OPENINGS: dict[str, str] = {
    "DIET": "关于饮食，关键不是“什么都不能吃”，而是控制总量、选对种类、调整进食顺序。",
    "EXERCISE": "运动是降糖性价比最高的方式之一，核心是强度合适、时机对、注意安全。",
    "MEDICATION": "用药方面最需要守住的底线是：不自行加量、减量或停药。",
    "MONITORING": "监测的意义在于看清趋势，而不是纠结某一次数字。",
    "GLUCOSE_QUERY": "我按“看数值、看趋势、找原因”三步来帮你解读。",
    "FORECAST": "血糖预测只能提示趋势和概率，不能替代实测，我按这个前提来解读。",
    "GENERAL_HEALTH": "这个问题和整体管理有关，我从可执行的角度说几点。",
    "GESTATIONAL": "妊娠期血糖管理需要同时兼顾妈妈和宝宝，目标和普通糖友不同，需要更细致一些。",
    "REMINDER": "我把提醒这件事帮你安排清楚。",
}

_ADVICE: dict[str, tuple[str, ...]] = {
    "DIET": (
        "主食定量并优先低 GI：每餐主食约一个拳头大小，用全谷物、杂豆替换 1/3 白米白面，少喝粥和米糊等糊化食物。",
        "调整进餐顺序：先吃蔬菜，再吃鱼肉蛋豆等蛋白质，最后吃主食，能明显降低餐后血糖峰值。",
        "早餐要有蛋白质和膳食纤维，例如无糖豆浆或牛奶 + 鸡蛋 + 全麦面包 + 一小份蔬菜，避免“白粥 + 馒头 + 咸菜”的组合。",
        "水果放在两餐之间，每次约一个拳头，优先苹果、柚子、草莓等低 GI 水果；血糖明显偏高时先暂停。",
        "用“餐后 2 小时血糖”验证效果：同一餐吃两次、对比数值，找出真正让你升糖的食物。",
    ),
    "EXERCISE": (
        "每周累计至少 150 分钟中等强度有氧运动（快走、骑车、游泳），拆成 5 天、每次 30 分钟更容易坚持。",
        "每周加 2–3 次抗阻训练（弹力带、深蹲、靠墙俯卧撑），肌肉是消耗葡萄糖的主力。",
        "从餐后 1 小时开始运动，降糖效果最好；避免空腹做剧烈运动。",
        "运动前后各测一次血糖，随身带 15 克快速碳水；血糖高于 13.9 mmol/L 且尿酮阳性时暂停运动。",
        "穿合脚的运动鞋，运动后检查双脚有无红肿、水泡或破损。",
    ),
    "MEDICATION": (
        "按医嘱定时定量服药，不自行加量、减量或停药；漏服时不要下次双倍补服，按说明书或咨询医生。",
        "二甲双胍通常随餐或餐后服用以减少胃肠反应；磺脲类和格列奈类药物要警惕低血糖。",
        "SGLT2 抑制剂（如达格列净）需注意泌尿生殖道感染和酮症风险，手术、禁食前要听医生意见是否暂停。",
        "胰岛素优先选择腹部（避开脐周 5 厘米）、大腿外侧、上臂外侧注射，并在同一区域内按网格轮换，避免脂肪增生。",
        "任何剂量调整都必须由主治医生基于连续血糖记录决定，本服务不提供剂量建议。",
        "每 3–6 个月复查肝肾功能和糖化血红蛋白，就诊时带上正在服用的全部药物（包括保健品）。",
    ),
    "MONITORING": (
        "血糖未达标或正在调整治疗时，每天测 4–7 次：空腹、三餐后 2 小时、睡前；稳定后每周测 2–4 天。",
        "测前用温水洗手并擦干，不用未干的酒精消毒，采血部位在指腹两侧轮换。",
        "血糖仪定期用质控液校准，试纸避光防潮并在有效期内使用；更换试纸批号时先做一次比对。",
        "记录要带上下文：时间、数值、吃了什么、运动量、用药情况，复诊时给医生看。",
        "每 3 个月查一次糖化血红蛋白，结合 TIR（目标 70% 以上）综合判断。",
    ),
    "GLUCOSE_QUERY": (
        "先对照目标范围：低于 3.9 mmol/L 按低血糖处理，高于 10.0 mmol/L 需要找原因。",
        "单次偏高先排除测量误差、饮食过量、情绪应激、感染和睡眠不足，不要立刻自行加药。",
        "同一时段连续 3 天偏高，或波动明显变大，把记录整理好并联系医生调整方案。",
        "关注 TIR 和波动幅度，比盯住某一个点更有意义。",
    ),
    "FORECAST": (
        "预测基于历史血糖模式，反映的是趋势概率，不能替代实测。",
        "若预测走低，提前 15–30 分钟补充少量碳水；若预测走高，先核对是否漏服、进食过量或存在应激。",
        "预测区间（p10–p90）越宽说明不确定性越大，建议缩短复测间隔。",
        "把预测结果和复测值对照，能帮你更早发现低血糖。",
    ),
    "GENERAL_HEALTH": (
        "糖尿病管理看“五驾马车”：饮食、运动、药物、监测、教育，缺一不可。",
        "每年查一次眼底和尿微量白蛋白，每次复诊检查双脚，尽早发现并发症。",
        "血压尽量控制在 130/80 mmHg 以下，血脂目标由医生根据心血管风险制定。",
        "规律作息、管理压力，睡眠不足和焦虑都会推高血糖。",
    ),
    "GESTATIONAL": (
        "血糖目标更严格：空腹 <5.3 mmol/L、餐后 1 小时 <7.8 mmol/L、餐后 2 小时 <6.7 mmol/L，具体以产科医生要求为准。",
        "血糖控制不佳会增加巨大儿、胎儿低血糖、难产和子痫前期的风险，规律监测是关键。",
        "少量多餐，三大餐加 2~3 次加餐，主食定量并优先低 GI，保证优质蛋白和膳食纤维。",
        "无产科禁忌时，餐后散步 20~30 分钟有助于改善餐后血糖，避免仰卧位运动和有跌倒风险的动作。",
        "产后 6~12 周做 75 克葡萄糖耐量试验复查，此后每 1~3 年复查一次，关注远期 2 型糖尿病风险。",
    ),
    "REMINDER": (
        "提醒时间建议设在早餐前、晚餐后等固定节点，更容易形成习惯。",
        "同时开启手机通知权限，避免静音或省电模式漏掉提醒。",
        "提醒只是辅助，仍建议每周固定一天核对记录是否完整。",
    ),
}

_CLOSINGS: dict[str, str] = {
    "DIET": "建议先选 1–2 条最容易执行的改动坚持两周，用餐后血糖验证效果，再逐步调整。",
    "EXERCISE": "开始新运动计划前，尤其是合并心血管疾病或足部病变时，请先让医生评估运动风险。",
    "MEDICATION": "任何用药调整都请先和主治医生确认；若出现心慌、出冷汗、意识模糊等低血糖表现，先按低血糖处理并及时就医。",
    "MONITORING": "把最近 3–7 天的记录整理好，下次复诊时和医生一起复盘，比单独看某一次数值更有价值。",
    "GLUCOSE_QUERY": "如果方便，把最近 3–7 天的空腹和餐后血糖记录发我，我可以帮你一起看趋势。",
    "FORECAST": "预测结果仅供安排进食和复测节奏参考，出现明显症状时以实测和身体感受为准。",
    "GENERAL_HEALTH": "把血糖、饮食、运动记录整理好，下次复诊时一起带给医生；调整方案后如有明显不适，请及时就医。",
    "GESTATIONAL": "妊娠期用药和胰岛素方案必须由产科与内分泌科医生共同决定，不要自行调整；出现头晕、心慌、宫缩或阴道流血时及时就医。",
    "REMINDER": "提醒设置好后，建议先试运行一天，确认能按时收到通知。",
}

_EMERGENCY_CRITICAL_BODY = (
    "🚨 **这可能是需要立即处理的糖尿病急症，请不要在家等待。请立即拨打 120 或前往最近医院急诊。**\n\n"
    "**等待急救时请这样做：**\n"
    "1. 让患者平卧或侧卧，保持呼吸道通畅；意识不清时不要喂食、喂水或喂药。\n"
    "2. 记录最后进食时间、用药时间和最近一次血糖值，交给急救人员。\n"
    "3. 若患者意识清醒、能自主吞咽且血糖低于 3.9 mmol/L，可少量补充含糖饮料；不能吞咽时不要强行喂。\n"
    "4. 不要自行注射胰岛素或调整任何药物剂量。\n\n"
    "这类情况常见于严重低血糖、酮症酸中毒或高渗状态，必须由急诊评估和处置。"
)

_EMERGENCY_URGENT_BODY = (
    "⚠️ **这很可能是低血糖，需要立刻处理。请立即补充约 15 克快速吸收碳水，然后复测血糖。**\n\n"
    "**按“15-15 法则”处理：**\n"
    "1. 立即吃约 15 克快速碳水：3~4 片葡萄糖片、150 毫升含糖饮料、1 汤匙蜂蜜或 3 块方糖。\n"
    "2. 静坐 15 分钟后复测血糖；仍低于 3.9 mmol/L 就再补 15 克，直到血糖回升。\n"
    "3. 血糖恢复后，如果离下一餐还有 1 小时以上，加一份含蛋白质的小加餐（如牛奶 + 全麦饼干）。\n"
    "4. 不要用巧克力、蛋糕代替快速碳水（脂肪会延缓吸收），也不要在这时注射胰岛素。\n\n"
    "**之后要复盘诱因**：是否漏餐、运动量过大、药物与进食不匹配。把这次的时间、血糖和用药记录下来，"
    "复诊时告诉医生；如果反复发生低血糖，请联系医生评估方案。"
)


class TemplateComposer(AnswerComposer):
    """基于规则与检索片段的确定性中文回答生成器。"""

    def compose(self, ctx: AnswerContext) -> str:
        """生成完整回答（未追加免责声明，由安全后处理统一追加）。"""
        if ctx.intent == "OFF_TOPIC":
            return REFUSAL_TEXT

        if ctx.is_greeting:
            return self._compose_greeting(ctx)

        if ctx.intent == "EMERGENCY" or ctx.emergency_severity in ("urgent", "critical"):
            return self._compose_emergency(ctx)

        sections: list[str] = [self._opening(ctx)]

        data_bullets = self._data_bullets(ctx)
        if data_bullets:
            sections.append("**你的数据**\n" + "\n".join(f"- {item}" for item in data_bullets))

        value_comment = self._value_comment(ctx)
        if value_comment:
            sections.append(value_comment)

        points = list(_ADVICE.get(ctx.intent, _ADVICE["GENERAL_HEALTH"]))
        sections.append(
            "**建议这样做**\n" + "\n".join(f"{index}. {point}" for index, point in enumerate(points, 1))
        )

        citation_bullets = self._citation_bullets(ctx)
        if citation_bullets:
            sections.append("**指南依据**\n" + "\n".join(f"- {item}" for item in citation_bullets))

        if ctx.dosage_requested:
            sections.append(DOSAGE_NOTICE_TEXT)

        closing = _CLOSINGS.get(ctx.intent, _CLOSINGS["GENERAL_HEALTH"])
        sections.append(closing)
        return "\n\n".join(section for section in sections if section)

    # ------------------------------------------------------------------
    # 开场与收尾
    # ------------------------------------------------------------------
    def _opening(self, ctx: AnswerContext) -> str:
        """个性化开场：昵称 + 意图引导 + 数据提示。"""
        prefix = f"{ctx.nickname}，" if ctx.nickname else ""
        label = _INTENT_LABELS.get(ctx.intent, "健康管理")
        opening = f"{prefix}你问的是{label}方面的问题。{_OPENINGS.get(ctx.intent, '')}"
        if ctx.diabetes_type:
            opening += f"考虑到你是 {ctx.diabetes_type} 患者，目标范围按 {ctx.target_low:g}–{ctx.target_high:g} mmol/L 来看。"
        return opening

    def _compose_greeting(self, ctx: AnswerContext) -> str:
        """问候语：简短介绍能力边界。"""
        prefix = f"{ctx.nickname}，" if ctx.nickname else ""
        return (
            f"{prefix}你好，我是 GlucoPilot 的健康助手，可以帮你解读血糖数据、给出饮食和运动建议、"
            "处理低血糖等常见问题。你可以直接告诉我最近的血糖数值、想了解的主题，"
            "或者让我帮你设置测糖提醒。"
        )

    def _compose_emergency(self, ctx: AnswerContext) -> str:
        """急症分级回答：危重立即 120，典型低血糖先补 15g 碳水。"""
        if ctx.emergency_severity == "critical":
            body = _EMERGENCY_CRITICAL_BODY
            signals = "、".join(ctx.emergency_signals[:3])
            if signals:
                body = f"**识别到的危险信号：{signals}。**\n\n{body}"
            return body
        return _EMERGENCY_URGENT_BODY

    # ------------------------------------------------------------------
    # 数据与引用
    # ------------------------------------------------------------------
    def _data_bullets(self, ctx: AnswerContext) -> list[str]:
        """把工具结果转成自然语言要点。"""
        bullets: list[str] = []
        failed: list[str] = []
        profile = ctx.profile or {}

        for observation in ctx.tool_results:
            if not observation.ok:
                failed.append(observation.name)
                continue
            data = observation.data
            if observation.name == "get_patient_profile" and isinstance(data, dict):
                bullet = self._profile_bullet(data)
                if bullet:
                    bullets.append(bullet)
            elif observation.name == "get_glucose_summary" and isinstance(data, dict):
                bullet = self._summary_bullet(data)
                if bullet:
                    bullets.append(bullet)
            elif observation.name == "get_recent_readings" and isinstance(data, list) and data:
                bullets.append(self._readings_bullet(data))
            elif observation.name == "get_recent_alerts" and isinstance(data, list):
                if data:
                    bullets.append(self._alerts_bullet(data))
            elif observation.name == "create_glucose_reminder" and isinstance(data, dict):
                bullets.append(self._reminder_bullet(data))

        if profile and not any("档案" in bullet for bullet in bullets):
            bullet = self._profile_bullet(profile)
            if bullet:
                bullets.insert(0, bullet)

        if failed:
            readable = "、".join(sorted({_TOOL_LABELS.get(name, name) for name in failed}))
            bullets.append(f"本次未能从业务系统获取{readable}，下面先按通用建议回答。")
        return bullets

    @staticmethod
    def _profile_bullet(profile: dict[str, Any]) -> str:
        """患者档案 → 要点。"""
        diabetes_type = profile.get("diabetes_type") or profile.get("diabetesType")
        target_low = profile.get("target_low", profile.get("targetLow"))
        target_high = profile.get("target_high", profile.get("targetHigh"))
        height = profile.get("height_cm", profile.get("heightCm"))
        weight = profile.get("weight_kg", profile.get("weightKg"))
        age = profile.get("age")
        parts: list[str] = []
        if diabetes_type:
            parts.append(f"分型 {diabetes_type}")
        if age:
            parts.append(f"{_fmt(age, 0)} 岁")
        if target_low is not None and target_high is not None:
            parts.append(f"目标范围 {_fmt(target_low)}–{_fmt(target_high)} mmol/L")
        if height and weight:
            try:
                bmi = float(weight) / (float(height) / 100.0) ** 2
                parts.append(f"BMI {bmi:.1f}")
            except (TypeError, ValueError, ZeroDivisionError):
                pass
        return f"你的档案：{'，'.join(parts)}。" if parts else ""

    @staticmethod
    def _summary_bullet(summary: dict[str, Any]) -> str:
        """7 天汇总 → 要点。"""
        days = summary.get("days")
        count = summary.get("count")
        avg = summary.get("avg")
        fasting = summary.get("fasting_avg", summary.get("fastingAvg"))
        postprandial = summary.get("postprandial_avg", summary.get("postprandialAvg"))
        tir = summary.get("tir")
        if avg is None and fasting is None:
            return ""
        parts = [f"近 {days or '7'} 天共 {count or '若干'} 条记录"]
        if avg is not None:
            parts.append(f"平均 {_fmt(avg)} mmol/L")
        if fasting is not None:
            parts.append(f"空腹均值 {_fmt(fasting)}")
        if postprandial is not None:
            parts.append(f"餐后均值 {_fmt(postprandial)}")
        if tir is not None:
            parts.append(f"TIR {_fmt(_as_percent(tir))}%")
        first, rest = parts[0], "，".join(parts[1:])
        return f"{first}：{rest}。" if rest else f"{first}。"

    @staticmethod
    def _readings_bullet(readings: list[dict[str, Any]]) -> str:
        """最近读数 → 要点。"""
        latest = readings[0]
        value = latest.get("value")
        if value is None:
            return ""
        measured_at = str(latest.get("measured_at") or latest.get("measuredAt") or "").replace("T", " ")
        period = _PERIOD_LABELS.get(str(latest.get("period") or ""), str(latest.get("period") or ""))
        level = _LEVEL_LABELS.get(str(latest.get("level") or ""), str(latest.get("level") or ""))
        descriptors = "，".join(item for item in (period, level) if item)
        suffix = f"（{descriptors}）" if descriptors else ""
        timestamp = f"，{measured_at}" if measured_at else ""
        return f"最近一次记录：{_fmt(value)} mmol/L{timestamp}{suffix}。"

    @staticmethod
    def _alerts_bullet(alerts: list[dict[str, Any]]) -> str:
        """近期告警 → 要点。"""
        latest = alerts[0]
        title = latest.get("title") or latest.get("alert_type") or "血糖异常"
        severity = _SEVERITY_LABELS.get(str(latest.get("severity") or ""), str(latest.get("severity") or ""))
        created_at = str(latest.get("created_at") or latest.get("createdAt") or "").replace("T", " ")
        suffix = f"，{created_at}" if created_at else ""
        return f"近期有 {len(alerts)} 条告警，最近一条：{title}（{severity}）{suffix}；建议复盘当时的饮食和用药。"

    @staticmethod
    def _reminder_bullet(data: dict[str, Any]) -> str:
        """提醒创建结果 → 要点。"""
        label = data.get("label") or "血糖监测"
        remind_time = data.get("remind_time") or data.get("remindTime") or ""
        weekdays = data.get("weekdays") or ""
        parts = [f"已创建提醒：{label}"]
        if remind_time:
            parts.append(f"每天 {remind_time}")
        if weekdays:
            parts.append(f"重复日 {weekdays}")
        return "，".join(parts) + "。"

    def _citation_bullets(self, ctx: AnswerContext) -> list[str]:
        """引用知识库要点（最多 3 条，控制长度）。"""
        bullets: list[str] = []
        for citation in ctx.citations[:3]:
            snippet = citation.snippet.strip().lstrip("…").rstrip("。；; ")
            snippet = _trim(snippet, 120).rstrip("，；;。 ")
            if snippet:
                bullets.append(f"《{citation.title}》：{snippet}。")
        return bullets

    # ------------------------------------------------------------------
    # 数值解读
    # ------------------------------------------------------------------
    def _value_comment(self, ctx: AnswerContext) -> str:
        """如果问题里带了血糖数值，给出针对性解读。"""
        match = _VALUE_RE.search(ctx.question)
        if not match:
            return ""
        value = float(match.group(1))
        if not 2.0 <= value <= 30.0:
            return ""
        if value < ctx.target_low:
            return (
                f"你提到的 {value:.1f} mmol/L 低于目标下限 {ctx.target_low:g}，属于低血糖范围，"
                "应优先按低血糖处理，而不是先调整饮食或药物。"
            )
        if "空腹" in ctx.question and value > 7.0:
            return (
                f"你提到的空腹血糖 {value:.1f} mmol/L 高于常用的空腹目标（4.4–7.0 mmol/L），"
                "但单次结果不足以说明问题，建议连续记录 3–7 天并带着记录复诊。"
            )
        if value > ctx.target_high:
            return (
                f"你提到的 {value:.1f} mmol/L 高于目标上限 {ctx.target_high:g}，"
                "先排查饮食、情绪、感染和测量误差，不要自行加药。"
            )
        return (
            f"你提到的 {value:.1f} mmol/L 在目标范围 {ctx.target_low:g}–{ctx.target_high:g} 内，"
            "继续保持，同时关注波动幅度。"
        )


class OfflineStubProvider(LLMProvider):
    """离线 Provider：不访问外网，供演示、单测与评测使用。"""

    name = "stub"
    supports_tools = False
    supports_llm = False

    def __init__(self) -> None:
        self._composer = TemplateComposer()

    async def stream_chat(
        self,
        messages: list[ChatMessage],
        *,
        tools: list[ToolSchema] | None = None,
        temperature: float | None = None,
        max_tokens: int | None = None,
    ) -> AsyncIterator[ChatChunk]:
        """测试桩不参与真实生成，返回一段基于模板的兜底回答。"""
        question = next((message.content for message in reversed(messages) if message.role == "user"), "")
        ctx = AnswerContext(question=question, intent="GENERAL_HEALTH")
        yield ChatChunk(
            delta=self._composer.compose(ctx),
            finish_reason="stop",
            usage=Usage(),
        )

    async def complete(
        self,
        messages: list[ChatMessage],
        *,
        tools: list[ToolSchema] | None = None,
        temperature: float | None = None,
        max_tokens: int | None = None,
    ) -> ChatResult:
        """测试桩不产生工具调用，返回空结果。"""
        return ChatResult(content="", tool_calls=[], usage=Usage(), finish_reason="stop")


def _fmt(value: Any, digits: int = 1) -> str:
    """安全地把数值格式化为固定小数位字符串。"""
    try:
        number = float(value)
    except (TypeError, ValueError):
        return str(value)
    if number.is_integer() and digits <= 0:
        return str(int(number))
    return f"{number:.{digits}f}"


def _as_percent(value: Any) -> float:
    """兼容后端 0~1 比例与 0~100 百分数两种 TIR 表示。"""
    try:
        number = float(value)
    except (TypeError, ValueError):
        return 0.0
    return number * 100.0 if 0.0 <= number <= 1.0 else number


def _trim(text: str, limit: int) -> str:
    """截断文本并补省略号。"""
    text = text.strip()
    if len(text) <= limit:
        return text
    for delimiter in ("。", "；", "！", "？", "，"):
        index = text[:limit].rfind(delimiter)
        if index >= limit // 2:
            return text[: index + 1]
    return text[:limit].rstrip() + "…"


#: 工具名 → 中文名，用于降级提示
_TOOL_LABELS: dict[str, str] = {
    "get_patient_profile": "患者档案",
    "get_glucose_summary": "血糖汇总",
    "get_recent_readings": "近期血糖记录",
    "get_recent_alerts": "血糖告警",
    "create_glucose_reminder": "监测提醒",
    "search_medical_knowledge": "知识库",
}

#: Java 侧枚举 → 中文可读文案
_PERIOD_LABELS: dict[str, str] = {
    "BREAKFAST_PRE": "早餐前",
    "BREAKFAST_1H": "早餐后 1 小时",
    "BREAKFAST_2H": "早餐后 2 小时",
    "LUNCH_PRE": "午餐前",
    "LUNCH_1H": "午餐后 1 小时",
    "LUNCH_2H": "午餐后 2 小时",
    "DINNER_PRE": "晚餐前",
    "DINNER_1H": "晚餐后 1 小时",
    "DINNER_2H": "晚餐后 2 小时",
    "BEDTIME": "睡前",
    "MIDNIGHT": "凌晨",
    "RANDOM": "随机",
    "FASTING": "空腹",
}
_LEVEL_LABELS: dict[str, str] = {
    "LOW": "偏低",
    "VERY_LOW": "显著偏低",
    "IN_RANGE": "正常",
    "HIGH": "偏高",
    "VERY_HIGH": "显著偏高",
    "CRITICAL": "危急",
}
_SEVERITY_LABELS: dict[str, str] = {
    "LOW": "低危",
    "MEDIUM": "中危",
    "HIGH": "高危",
    "CRITICAL": "危急",
}

#: 未使用的常量保留导出，便于上层按需复用统一文案
__all__ = ["OfflineStubProvider", "TemplateComposer"]
