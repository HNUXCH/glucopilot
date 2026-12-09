"""测试全局夹具：强制离线、可复现的运行环境。

**为什么必须这么做**

1. 单元测试不能被开发者本机的 ``.env`` 影响 —— 一旦填了真实 ``DEEPSEEK_API_KEY``，
   同样的断言就会因为模型输出不同而失败（本仓库确实踩过这个坑）；
2. CI 环境没有外网，真实模型调用会直接超时；
3. 真实模型有随机性且耗时不可控（数秒级），不适合作为回归测试的执行环境。

因此这里在**任何测试模块导入 app 之前**把 Provider 固定为 ``mock``。
``app.config.Settings`` 每次实例化都会重新读环境变量，而环境变量优先级高于 ``.env``，
所以在此设置即可生效。
"""

from __future__ import annotations

import os

# 强制离线：测试专用 stub Provider + 本地哈希向量，工具规划走规则
os.environ["APP_ENV"] = "test"
os.environ["LLM_PROVIDER"] = "stub"
os.environ["EMBEDDING_PROVIDER"] = "hash_tfidf"
os.environ["AGENT_LLM_PLANNING"] = "false"

# 清掉可能存在的真实 Key，避免被其它分支读到
for _key in ("LLM_API_KEY", "DEEPSEEK_API_KEY", "OPENAI_API_KEY"):
    os.environ.pop(_key, None)
