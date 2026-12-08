-- =====================================================================
-- GlucoPilot 糖航 · 数据库 Schema
-- 方言：H2(MODE=MySQL) / MySQL 8.0+ 双兼容
-- 约定：不使用 ENGINE / COMMENT / JSON / UNSIGNED 等方言特性；
--       唯一约束使用表内 CONSTRAINT，二级索引见 mysql-indexes.sql
-- 逻辑删除统一使用 deleted 标记（MyBatis-Plus @TableLogic）
-- =====================================================================

-- ---------------------------------------------------------------
-- 1. 运营端账号
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_admin (
    id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    real_name     VARCHAR(64),
    role          VARCHAR(32)  NOT NULL,
    phone         VARCHAR(32),
    status        TINYINT      NOT NULL DEFAULT 1,
    last_login_at TIMESTAMP    NULL,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_admin_username UNIQUE (username)
);

-- ---------------------------------------------------------------
-- 2. 患者（原「小程序用户」）
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS patient (
    id             BIGINT       AUTO_INCREMENT PRIMARY KEY,
    open_id        VARCHAR(64)  NOT NULL,
    phone          VARCHAR(32),
    nickname       VARCHAR(64)  NOT NULL,
    avatar         VARCHAR(255),
    gender         TINYINT      NOT NULL DEFAULT 0,
    birth_year     INT,
    height_cm      DECIMAL(4,1),
    weight_kg      DECIMAL(4,1),
    diabetes_type  VARCHAR(16)  NOT NULL DEFAULT 'T2',
    diagnosed_at   DATE         NULL,
    target_low     DECIMAL(4,1) NOT NULL DEFAULT 3.9,
    target_high    DECIMAL(4,1) NOT NULL DEFAULT 10.0,
    points_balance INT          NOT NULL DEFAULT 0,
    city           VARCHAR(64),
    status         VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    last_active_at TIMESTAMP    NULL,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted        TINYINT      NOT NULL DEFAULT 0,
    CONSTRAINT uk_patient_open_id UNIQUE (open_id)
);

-- ---------------------------------------------------------------
-- 3. 血糖仪设备（用户购买后与小程序一一绑定）
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS device (
    id                BIGINT       AUTO_INCREMENT PRIMARY KEY,
    sn                VARCHAR(64)  NOT NULL,
    model             VARCHAR(64)  NOT NULL,
    firmware_version  VARCHAR(32),
    battery           INT          NOT NULL DEFAULT 100,
    status            VARCHAR(16)  NOT NULL DEFAULT 'UNBOUND',
    bound_patient_id  BIGINT       NULL,
    activated_at      TIMESTAMP    NULL,
    last_heartbeat_at TIMESTAMP    NULL,
    total_uploads     BIGINT       NOT NULL DEFAULT 0,
    manufacture_date  DATE         NULL,
    remark            VARCHAR(255),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted           TINYINT      NOT NULL DEFAULT 0,
    CONSTRAINT uk_device_sn UNIQUE (sn)
);

-- ---------------------------------------------------------------
-- 4. 设备绑定流水（一用户一设备，解绑后保留审计轨迹）
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS device_bind_log (
    id         BIGINT      AUTO_INCREMENT PRIMARY KEY,
    device_id  BIGINT      NOT NULL,
    patient_id BIGINT      NOT NULL,
    action     VARCHAR(16) NOT NULL,
    operator   VARCHAR(64),
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ---------------------------------------------------------------
-- 5. 血糖记录
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS glucose_reading (
    id          BIGINT       AUTO_INCREMENT PRIMARY KEY,
    patient_id  BIGINT       NOT NULL,
    device_id   BIGINT       NULL,
    glucose_value       DECIMAL(4,1) NOT NULL,
    measured_at TIMESTAMP    NOT NULL,
    period      VARCHAR(24)  NOT NULL DEFAULT 'RANDOM',
    source      VARCHAR(16)  NOT NULL DEFAULT 'DEVICE',
    level       VARCHAR(16)  NOT NULL DEFAULT 'IN_RANGE',
    note        VARCHAR(255),
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     TINYINT      NOT NULL DEFAULT 0
);

-- ---------------------------------------------------------------
-- 6. 社区帖子
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS post (
    id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
    patient_id    BIGINT       NOT NULL,
    title         VARCHAR(120) NOT NULL,
    content       TEXT         NOT NULL,
    images        TEXT,
    topic         VARCHAR(32),
    like_count    INT          NOT NULL DEFAULT 0,
    comment_count INT          NOT NULL DEFAULT 0,
    view_count    INT          NOT NULL DEFAULT 0,
    hot_score     DECIMAL(10,2) NOT NULL DEFAULT 0,
    status        VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    audit_score   DECIMAL(4,2),
    audit_reason  VARCHAR(255),
    audit_source  VARCHAR(16),
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       TINYINT      NOT NULL DEFAULT 0
);

-- ---------------------------------------------------------------
-- 7. 评论
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS comment (
    id         BIGINT      AUTO_INCREMENT PRIMARY KEY,
    post_id    BIGINT      NOT NULL,
    patient_id BIGINT      NOT NULL,
    parent_id  BIGINT      NOT NULL DEFAULT 0,
    content    VARCHAR(500) NOT NULL,
    like_count INT         NOT NULL DEFAULT 0,
    status     VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED',
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted    TINYINT     NOT NULL DEFAULT 0
);

-- ---------------------------------------------------------------
-- 8. 点赞
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS post_like (
    id         BIGINT    AUTO_INCREMENT PRIMARY KEY,
    post_id    BIGINT    NOT NULL,
    patient_id BIGINT    NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_post_like UNIQUE (post_id, patient_id)
);

-- ---------------------------------------------------------------
-- 9. 积分流水
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS points_record (
    id            BIGINT      AUTO_INCREMENT PRIMARY KEY,
    patient_id    BIGINT      NOT NULL,
    change_amount INT         NOT NULL,
    balance_after INT         NOT NULL,
    event_type    VARCHAR(32) NOT NULL,
    biz_id        VARCHAR(64),
    remark        VARCHAR(255),
    created_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ---------------------------------------------------------------
-- 10. 积分商城礼品
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mall_item (
    id             BIGINT       AUTO_INCREMENT PRIMARY KEY,
    name           VARCHAR(64)  NOT NULL,
    description    VARCHAR(255),
    image          VARCHAR(255),
    points_cost    INT          NOT NULL,
    stock          INT          NOT NULL DEFAULT 0,
    exchanged      INT          NOT NULL DEFAULT 0,
    category       VARCHAR(32),
    status         TINYINT      NOT NULL DEFAULT 1,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted        TINYINT      NOT NULL DEFAULT 0
);

-- ---------------------------------------------------------------
-- 11. 兑换订单
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS exchange_order (
    id          BIGINT      AUTO_INCREMENT PRIMARY KEY,
    order_no    VARCHAR(32) NOT NULL,
    patient_id  BIGINT      NOT NULL,
    item_id     BIGINT      NOT NULL,
    item_name   VARCHAR(64) NOT NULL,
    points_cost INT         NOT NULL,
    quantity    INT         NOT NULL DEFAULT 1,
    status      VARCHAR(16) NOT NULL DEFAULT 'CREATED',
    receiver    VARCHAR(64),
    phone       VARCHAR(32),
    address     VARCHAR(255),
    created_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ---------------------------------------------------------------
-- 12. AI 会话（糖糖健康顾问）
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_conversation (
    id                     BIGINT      AUTO_INCREMENT PRIMARY KEY,
    session_id             VARCHAR(64) NOT NULL,
    patient_id             BIGINT      NOT NULL,
    title                  VARCHAR(120),
    message_count          INT         NOT NULL DEFAULT 0,
    total_prompt_tokens    INT         NOT NULL DEFAULT 0,
    total_completion_tokens INT        NOT NULL DEFAULT 0,
    -- 长会话上下文压缩：滚动摘要 + 已摘要到的消息序号，避免历史无限膨胀
    context_summary        TEXT,
    summarized_until       INT         NOT NULL DEFAULT 0,
    provider               VARCHAR(32),
    status                 VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    last_message_at        TIMESTAMP   NULL,
    created_at             TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted                TINYINT     NOT NULL DEFAULT 0,
    CONSTRAINT uk_ai_session UNIQUE (session_id)
);

-- ---------------------------------------------------------------
-- 13. AI 消息（含 RAG 出处、工具调用、耗时，用于审计与评测）
--     client_msg_id 为客户端幂等键：网络重试/重复提交不会产生重复消息
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_message (
    id                BIGINT      AUTO_INCREMENT PRIMARY KEY,
    conversation_id   BIGINT      NOT NULL,
    session_id        VARCHAR(64) NOT NULL,
    client_msg_id     VARCHAR(64),
    sequence_no       INT         NOT NULL DEFAULT 0,
    role              VARCHAR(16) NOT NULL,
    content           TEXT        NOT NULL,
    intent            VARCHAR(32),
    retrieved_chunks  TEXT,
    tool_calls        TEXT,
    prompt_tokens     INT         NOT NULL DEFAULT 0,
    completion_tokens INT         NOT NULL DEFAULT 0,
    latency_ms        INT         NOT NULL DEFAULT 0,
    first_token_ms    INT         NOT NULL DEFAULT 0,
    model             VARCHAR(64),
    provider          VARCHAR(32),
    finish_reason     VARCHAR(32),
    error_code        VARCHAR(32),
    created_at        TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_ai_msg_client UNIQUE (conversation_id, client_msg_id)
);

-- ---------------------------------------------------------------
-- 14. 健康预警（规则引擎 + 模型预测产生）
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS health_alert (
    id         BIGINT      AUTO_INCREMENT PRIMARY KEY,
    patient_id BIGINT      NOT NULL,
    alert_type VARCHAR(32) NOT NULL,
    severity   VARCHAR(16) NOT NULL DEFAULT 'INFO',
    title      VARCHAR(120),
    message    VARCHAR(500),
    reading_id BIGINT      NULL,
    alert_value DECIMAL(4,1),
    status     VARCHAR(16) NOT NULL DEFAULT 'NEW',
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    handled_at TIMESTAMP   NULL
);

-- ---------------------------------------------------------------
-- 15. 测糖提醒
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS reminder (
    id         BIGINT      AUTO_INCREMENT PRIMARY KEY,
    patient_id BIGINT      NOT NULL,
    label      VARCHAR(64) NOT NULL,
    remind_time TIME       NOT NULL,
    weekdays   VARCHAR(32) NOT NULL DEFAULT '1,2,3,4,5,6,7',
    enabled    TINYINT     NOT NULL DEFAULT 1,
    last_fired DATE        NULL,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ---------------------------------------------------------------
-- 16. 运营审计日志
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS audit_log (
    id         BIGINT      AUTO_INCREMENT PRIMARY KEY,
    actor_type VARCHAR(16) NOT NULL,
    actor_id   BIGINT,
    actor_name VARCHAR(64),
    action     VARCHAR(64) NOT NULL,
    resource   VARCHAR(64),
    detail     VARCHAR(1000),
    ip         VARCHAR(64),
    trace_id   VARCHAR(64),
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ---------------------------------------------------------------
-- 17. AI 评测运行记录
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_eval_run (
    id              BIGINT      AUTO_INCREMENT PRIMARY KEY,
    name            VARCHAR(64) NOT NULL,
    total_cases     INT         NOT NULL DEFAULT 0,
    passed_cases    INT         NOT NULL DEFAULT 0,
    recall_at_k     DECIMAL(5,4),
    mrr             DECIMAL(5,4) NOT NULL DEFAULT 0,
    faithfulness    DECIMAL(5,4),
    refusal_acc     DECIMAL(5,4),
    duration_ms     BIGINT,
    detail_json     TEXT,
    created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ---------------------------------------------------------------
-- ---------------------------------------------------------------
-- 19. 文件资产（上传图片的元数据；字节本身在存储层）
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS file_asset (
    id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
    file_key      VARCHAR(128) NOT NULL,
    original_name VARCHAR(255),
    content_type  VARCHAR(64)  NOT NULL,
    size_bytes    BIGINT       NOT NULL DEFAULT 0,
    sha256        CHAR(64)     NOT NULL,
    uploader_type VARCHAR(16)  NOT NULL DEFAULT 'UNKNOWN',
    uploader_id   BIGINT       NULL,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_file_key UNIQUE (file_key)
);
-- 18. 系统配置（AI 开关、积分规则等热配置）
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_config (
    id           BIGINT       AUTO_INCREMENT PRIMARY KEY,
    config_key   VARCHAR(64)  NOT NULL,
    config_value VARCHAR(500) NOT NULL,
    description  VARCHAR(255),
    updated_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_app_config_key UNIQUE (config_key)
);
-- ---------------------------------------------------------------
-- 20. AI 回答反馈（badcase 池的来源）
--     一个患者对一条助手消息只有一票，改主意时更新而不是新增；
--     问题与答案不冗余存储，展示时按 message_id 回查，避免双写不一致。
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_feedback (
    id              BIGINT      AUTO_INCREMENT PRIMARY KEY,
    message_id      BIGINT      NOT NULL,
    conversation_id BIGINT      NOT NULL,
    patient_id      BIGINT      NOT NULL,
    rating          TINYINT     NOT NULL,
    reason          VARCHAR(32),
    comment         VARCHAR(500),
    created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_feedback_message_patient UNIQUE (message_id, patient_id)
);
