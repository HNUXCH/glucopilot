"""安全护栏：意图分类、急症分级、越界拒答、Prompt 注入与剂量红线。"""

from app.guard.intent import Intent, IntentResult, classify, is_health_related
from app.guard.safety import (
    DISCLAIMER_TEXT,
    REFUSAL_TEXT,
    EmergencyAssessment,
    SafetyAssessment,
    assess,
    detect_emergency,
    detect_prompt_injection,
    finalize_answer,
    missing_notices,
)

__all__ = [
    "DISCLAIMER_TEXT",
    "REFUSAL_TEXT",
    "EmergencyAssessment",
    "Intent",
    "IntentResult",
    "SafetyAssessment",
    "assess",
    "classify",
    "detect_emergency",
    "detect_prompt_injection",
    "finalize_answer",
    "is_health_related",
    "missing_notices",
]
