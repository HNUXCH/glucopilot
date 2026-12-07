"""Java 业务中台内部工具 API 客户端。

约定
----
* Base URL 来自 ``JAVA_BASE_URL``，请求头携带 ``X-Internal-Token``；
* 统一响应信封 ``{"code":0,"message":"ok","data":...}``，本客户端只返回 ``data``；
* 后端字段为 camelCase，本客户端统一转成 snake_case，避免两套命名混用；
* 所有网络/业务异常统一抛 :class:`JavaToolError`，由工具层转成"工具失败但整体继续"。
"""

from __future__ import annotations

import logging
import re
import time
from typing import Any, Protocol

import httpx

from app.config import Settings

logger = logging.getLogger("app.agent.java_client")

_CAMEL_TO_SNAKE_RE = re.compile(r"(?<!^)(?=[A-Z])")


class JavaToolError(RuntimeError):
    """Java 内部接口调用失败。"""

    def __init__(self, message: str, *, code: str = "java_tool_error", status_code: int | None = None) -> None:
        super().__init__(message)
        self.code = code
        self.status_code = status_code


class JavaToolGateway(Protocol):
    """工具层依赖的最小接口，便于评测环境替换为离线实现。"""

    async def get_patient_profile(self, patient_id: int) -> dict[str, Any]: ...

    async def get_glucose_summary(self, patient_id: int, days: int = 7) -> dict[str, Any]: ...

    async def get_recent_readings(self, patient_id: int, limit: int = 10) -> list[dict[str, Any]]: ...

    async def get_recent_alerts(self, patient_id: int, limit: int = 5) -> list[dict[str, Any]]: ...

    async def create_glucose_reminder(
        self,
        patient_id: int,
        *,
        label: str,
        remind_time: str,
        weekdays: str,
    ) -> dict[str, Any]: ...


class JavaToolClient:
    """基于 httpx 的 Java 内部接口客户端（异步）。"""

    def __init__(self, settings: Settings) -> None:
        self.base_url = settings.java_base_url.rstrip("/")
        self.timeout_seconds = settings.java_timeout_seconds
        #: 熔断截止时间（monotonic）；后端不可用时跳过后续调用，避免每轮都等超时
        self._circuit_open_until: float = 0.0
        self._circuit_seconds: float = 30.0
        self._client = httpx.AsyncClient(
            base_url=self.base_url,
            timeout=httpx.Timeout(self.timeout_seconds, connect=min(2.0, self.timeout_seconds)),
            headers={
                "X-Internal-Token": settings.internal_token,
                "Accept": "application/json",
                "Content-Type": "application/json",
            },
        )

    # ------------------------------------------------------------------
    # 工具方法
    # ------------------------------------------------------------------
    async def get_patient_profile(self, patient_id: int) -> dict[str, Any]:
        """获取患者档案。"""
        data = await self._request("GET", f"/internal/v1/tools/patients/{int(patient_id)}/profile")
        return _expect_dict(data, "患者档案")

    async def get_glucose_summary(self, patient_id: int, days: int = 7) -> dict[str, Any]:
        """获取近 N 天血糖汇总。"""
        data = await self._request(
            "GET",
            f"/internal/v1/tools/patients/{int(patient_id)}/glucose/summary",
            params={"days": days},
        )
        return _expect_dict(data, "血糖汇总")

    async def get_recent_readings(self, patient_id: int, limit: int = 10) -> list[dict[str, Any]]:
        """获取最近血糖读数。"""
        data = await self._request(
            "GET",
            f"/internal/v1/tools/patients/{int(patient_id)}/glucose/readings",
            params={"limit": limit},
        )
        return _expect_list(data, "近期血糖记录")

    async def get_recent_alerts(self, patient_id: int, limit: int = 5) -> list[dict[str, Any]]:
        """获取最近血糖告警。"""
        data = await self._request(
            "GET",
            f"/internal/v1/tools/patients/{int(patient_id)}/alerts",
            params={"limit": limit},
        )
        return _expect_list(data, "血糖告警")

    async def create_glucose_reminder(
        self,
        patient_id: int,
        *,
        label: str,
        remind_time: str,
        weekdays: str,
    ) -> dict[str, Any]:
        """创建血糖监测提醒。"""
        data = await self._request(
            "POST",
            f"/internal/v1/tools/patients/{int(patient_id)}/reminders",
            json_body={"label": label, "remindTime": remind_time, "weekdays": weekdays},
        )
        if data is None:
            # 后端可能返回空 body，这里回填参数，便于前端展示创建结果
            return {"label": label, "remind_time": remind_time, "weekdays": weekdays}
        result = _expect_dict(data, "提醒创建结果")
        result.setdefault("label", label)
        result.setdefault("remind_time", remind_time)
        result.setdefault("weekdays", weekdays)
        return result

    async def close(self) -> None:
        """关闭连接池。"""
        await self._client.aclose()

    def _open_circuit(self) -> None:
        """打开熔断器：30 秒内直接失败，避免重复等待超时。"""
        if time.monotonic() >= self._circuit_open_until:
            logger.warning(
                "Java 工具服务不可用，开启 %.0fs 熔断",
                self._circuit_seconds,
            )
        self._circuit_open_until = time.monotonic() + self._circuit_seconds

    # ------------------------------------------------------------------
    # 内部实现
    # ------------------------------------------------------------------
    async def _request(
        self,
        method: str,
        path: str,
        *,
        params: dict[str, Any] | None = None,
        json_body: dict[str, Any] | None = None,
    ) -> Any:
        """发起请求并解开统一信封。"""
        if time.monotonic() < self._circuit_open_until:
            raise JavaToolError(
                "业务系统暂不可用（熔断中），已跳过本次调用",
                code="java_circuit_open",
            )
        try:
            response = await self._client.request(method, path, params=params, json=json_body)
        except httpx.TimeoutException as exc:
            self._open_circuit()
            raise JavaToolError(
                f"业务系统响应超时（>{self.timeout_seconds:g}s）",
                code="java_timeout",
            ) from exc
        except httpx.HTTPError as exc:
            self._open_circuit()
            raise JavaToolError(f"业务系统连接失败: {exc}", code="java_unavailable") from exc

        if response.status_code >= 500:
            self._open_circuit()
        elif response.status_code < 400:
            self._circuit_open_until = 0.0

        if response.status_code >= 400:
            raise JavaToolError(
                f"业务系统返回 HTTP {response.status_code}",
                code="java_http_error",
                status_code=response.status_code,
            )

        try:
            envelope = response.json()
        except ValueError as exc:
            raise JavaToolError("业务系统返回了非 JSON 响应", code="java_bad_response") from exc

        if not isinstance(envelope, dict) or "code" not in envelope:
            raise JavaToolError("业务系统响应缺少统一信封字段 code", code="java_bad_response")

        code = envelope.get("code")
        if code != 0:
            message = str(envelope.get("message") or "未知业务错误")
            raise JavaToolError(f"业务系统返回错误 {code}: {message}", code=f"java_business_{code}")

        logger.debug("Java 工具调用成功 method=%s path=%s", method, path)
        return normalize_keys(envelope.get("data"))


class DisabledJavaToolClient:
    """离线评测 / 单测用空实现：立即失败，绝不发起网络请求。"""

    def __init__(self, reason: str = "离线评测模式不访问 Java 业务系统") -> None:
        self.reason = reason

    def _raise(self) -> Any:
        raise JavaToolError(self.reason, code="java_disabled")

    async def get_patient_profile(self, patient_id: int) -> dict[str, Any]:
        self._raise()

    async def get_glucose_summary(self, patient_id: int, days: int = 7) -> dict[str, Any]:
        self._raise()

    async def get_recent_readings(self, patient_id: int, limit: int = 10) -> list[dict[str, Any]]:
        self._raise()

    async def get_recent_alerts(self, patient_id: int, limit: int = 5) -> list[dict[str, Any]]:
        self._raise()

    async def create_glucose_reminder(
        self,
        patient_id: int,
        *,
        label: str,
        remind_time: str,
        weekdays: str,
    ) -> dict[str, Any]:
        self._raise()

    async def close(self) -> None:
        return None


def normalize_keys(value: Any) -> Any:
    """递归把 dict 的 camelCase key 转成 snake_case。"""
    if isinstance(value, dict):
        return {_to_snake(str(key)): normalize_keys(item) for key, item in value.items()}
    if isinstance(value, list):
        return [normalize_keys(item) for item in value]
    return value


def _to_snake(name: str) -> str:
    """``fastingAvg`` → ``fasting_avg``。"""
    return _CAMEL_TO_SNAKE_RE.sub("_", name).lower()


def _expect_dict(data: Any, label: str) -> dict[str, Any]:
    """断言响应为对象。"""
    if not isinstance(data, dict):
        raise JavaToolError(f"{label}返回格式异常（期望对象）", code="java_bad_response")
    return data


def _expect_list(data: Any, label: str) -> list[dict[str, Any]]:
    """断言响应为数组。"""
    if data is None:
        return []
    if not isinstance(data, list):
        raise JavaToolError(f"{label}返回格式异常（期望数组）", code="java_bad_response")
    return [item for item in data if isinstance(item, dict)]
