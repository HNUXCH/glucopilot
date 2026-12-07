-- ============================================================
-- GlucoPilot 二级索引（MySQL 8.0）
--
-- schema.sql 里只建表与唯一约束；本文件补齐查询路径上的二级索引。
-- 只在 MySQL 上执行，H2（本地演示）数据量小，用不到。
--
-- 执行方式（一次性，幂等性由人工保证）：
--   mysql -u glucopilot -p glucopilot < server/src/main/resources/db/mysql-indexes.sql
--
-- 注意：MySQL 不支持 CREATE INDEX IF NOT EXISTS，重复执行会报 1061 Duplicate key name，
-- 忽略即可。新增索引请一并更新 docs/performance.md §8 的对照表。
-- ============================================================

-- ---------------------------------------------------------------
-- glucose_reading
--   患者维度：WHERE patient_id=? AND deleted=0 AND measured_at BETWEEN ? AND ?
--   平台维度：WHERE deleted=0 AND measured_at >= ?        （看板聚合，扫全表）
--   单患者一次查询能走 (patient_id, deleted, measured_at) 直接定位区间并顺序读；
--   平台聚合走 (deleted, measured_at) 避免全表扫。
-- ---------------------------------------------------------------
CREATE INDEX idx_glucose_patient_time ON glucose_reading (patient_id, deleted, measured_at);
CREATE INDEX idx_glucose_time         ON glucose_reading (deleted, measured_at);
CREATE INDEX idx_glucose_device       ON glucose_reading (device_id, measured_at);

-- ---------------------------------------------------------------
-- ai_message
--   会话回放：WHERE conversation_id=? ORDER BY sequence_no
--   运营统计：WHERE role='user'|'assistant' AND created_at >= ?
--   全局流式审计：WHERE created_at >= ?
-- ---------------------------------------------------------------
CREATE INDEX idx_ai_msg_conv_seq   ON ai_message (conversation_id, sequence_no);
CREATE INDEX idx_ai_msg_role_time  ON ai_message (role, created_at);
CREATE INDEX idx_ai_msg_time       ON ai_message (created_at);

-- ---------------------------------------------------------------
-- ai_conversation
--   患者会话列表：WHERE patient_id=? AND deleted=0 ORDER BY last_message_at DESC
--   运营列表：    WHERE deleted=0 ORDER BY last_message_at DESC
-- ---------------------------------------------------------------
CREATE INDEX idx_ai_conv_patient ON ai_conversation (patient_id, deleted, last_message_at);
CREATE INDEX idx_ai_conv_recent  ON ai_conversation (deleted, last_message_at);

-- ---------------------------------------------------------------
-- post
--   社区信息流：WHERE status='PUBLISHED' AND deleted=0 ORDER BY created_at DESC
--   运营审核：  WHERE status=? AND deleted=0 ORDER BY created_at DESC
--   我的帖子：  WHERE patient_id=? AND deleted=0
--   (status, deleted, created_at) 同时服务前两种，且排序可走索引，避免 filesort
-- ---------------------------------------------------------------
CREATE INDEX idx_post_status_time  ON post (status, deleted, created_at);
CREATE INDEX idx_post_patient      ON post (patient_id, deleted, created_at);
CREATE INDEX idx_post_hot          ON post (status, deleted, hot_score);

-- ---------------------------------------------------------------
-- comment：WHERE post_id=? AND deleted=0 ORDER BY created_at
-- ---------------------------------------------------------------
CREATE INDEX idx_comment_post ON comment (post_id, deleted, created_at);
CREATE INDEX idx_comment_patient ON comment (patient_id, created_at);

-- ---------------------------------------------------------------
-- post_like：唯一键已覆盖 (post_id, patient_id)；补「我赞过的」
-- ---------------------------------------------------------------
CREATE INDEX idx_like_patient ON post_like (patient_id, created_at);

-- ---------------------------------------------------------------
-- points_record：WHERE patient_id=? ORDER BY created_at DESC
--   biz_id 用于幂等校验（同一业务事件不重复加分）
-- ---------------------------------------------------------------
CREATE INDEX idx_points_patient_time ON points_record (patient_id, created_at);
CREATE INDEX idx_points_biz          ON points_record (biz_id);

-- ---------------------------------------------------------------
-- exchange_order
--   order_no 原本只有 NOT NULL，没有唯一约束 —— 补上，防止重复单号
--   患者订单：WHERE patient_id=? ORDER BY created_at DESC
--   运营订单：WHERE status=? ORDER BY created_at DESC
-- ---------------------------------------------------------------
CREATE UNIQUE INDEX uk_order_no ON exchange_order (order_no);
CREATE INDEX idx_order_patient ON exchange_order (patient_id, created_at);
CREATE INDEX idx_order_status  ON exchange_order (status, created_at);

-- ---------------------------------------------------------------
-- health_alert
--   患者预警列表：WHERE patient_id=? ORDER BY created_at DESC
--   运营待处理：  WHERE status=? ORDER BY created_at DESC
-- ---------------------------------------------------------------
CREATE INDEX idx_alert_patient ON health_alert (patient_id, created_at);
CREATE INDEX idx_alert_status  ON health_alert (status, created_at);

-- ---------------------------------------------------------------
-- reminder：按患者 + 是否启用筛选
-- ---------------------------------------------------------------
CREATE INDEX idx_reminder_patient ON reminder (patient_id, enabled);

-- ---------------------------------------------------------------
-- audit_log：按时间倒序翻页；按操作人追溯
-- ---------------------------------------------------------------
CREATE INDEX idx_audit_time    ON audit_log (created_at);
CREATE INDEX idx_audit_actor   ON audit_log (actor_id, created_at);

-- ---------------------------------------------------------------
-- device_bind_log / mall_item / ai_eval_run
-- ---------------------------------------------------------------
CREATE INDEX idx_bind_patient ON device_bind_log (patient_id, created_at);
CREATE INDEX idx_bind_device  ON device_bind_log (device_id, created_at);
CREATE INDEX idx_mall_status  ON mall_item (status, deleted);
CREATE INDEX idx_eval_time    ON ai_eval_run (created_at);
