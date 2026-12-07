"""GlucoPilot AI 服务包。

本包提供 RAG 医学问答、Agent 工具编排、血糖时序预测与离线评测能力，
通过 FastAPI 暴露为独立的 Python 微服务，供 Java 业务中台调用。

注意：下面的线程数限制必须在导入 numpy / scikit-learn **之前**生效。
本服务定位为 CPU 受限的小型推理服务，单线程可避免 joblib 在部分受限
Windows 环境（无命名管道权限）下创建进程池失败，同时让训练耗时可预测。
"""

from __future__ import annotations

import os

for _env_name in ("OMP_NUM_THREADS", "OPENBLAS_NUM_THREADS", "MKL_NUM_THREADS", "NUMEXPR_NUM_THREADS"):
    os.environ.setdefault(_env_name, "1")


def _sanitize_no_proxy_env() -> None:
    """修复部分 Windows 终端注入的非法 ``NO_PROXY`` 条目。

    某些环境会把 ``NO_PROXY`` 写成 ``...,::1,[::1]``，httpx 在解析
    ``[::1]`` 时会抛 ``InvalidURL: Invalid port ':1]'``，导致任何 HTTP
    客户端都无法创建。这里移除带冒号的 IPv6 条目（保留 localhost /
    127.0.0.1），既不影响本机 Java 调用，也避免进程启动即崩溃。
    """
    for name in ("NO_PROXY", "no_proxy"):
        raw = os.environ.get(name)
        if not raw:
            continue
        entries: list[str] = []
        for item in raw.split(","):
            item = item.strip()
            if not item or ":" in item:
                continue
            if item not in entries:
                entries.append(item)
        os.environ[name] = ",".join(entries)


_sanitize_no_proxy_env()

__version__ = "1.0.0"
