package com.glucopilot.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.ai.entity.AiMessage;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AiMessageMapper extends BaseMapper<AiMessage> {

    @Select("""
            SELECT * FROM ai_message
            WHERE conversation_id = #{conversationId}
            ORDER BY sequence_no DESC, id DESC
            LIMIT #{limit}
            """)
    List<AiMessage> selectRecent(@Param("conversationId") Long conversationId, @Param("limit") int limit);

    @Select("""
            SELECT * FROM ai_message
            WHERE conversation_id = #{conversationId}
            ORDER BY sequence_no ASC, id ASC
            """)
    List<AiMessage> selectAllOrdered(@Param("conversationId") Long conversationId);

    @Select("""
            SELECT * FROM ai_message
            WHERE conversation_id = #{conversationId} AND client_msg_id = #{clientMsgId}
            """)
    AiMessage selectByClientMsgId(@Param("conversationId") Long conversationId,
                                  @Param("clientMsgId") String clientMsgId);

    @Select("SELECT COALESCE(MAX(sequence_no), 0) FROM ai_message WHERE conversation_id = #{conversationId}")
    int maxSequence(@Param("conversationId") Long conversationId);

    @Select("SELECT COUNT(*) FROM ai_message WHERE role = 'user' AND created_at >= #{from}")
    long countUserMessagesSince(@Param("from") LocalDateTime from);

    /** 某个患者当日已发起的对话轮数，用于每日配额。 */
    @Select("""
            SELECT COUNT(*) FROM ai_message m
              JOIN ai_conversation c ON m.conversation_id = c.id
            WHERE m.role = 'user' AND c.patient_id = #{patientId} AND m.created_at >= #{from}
            """)
    long countUserMessagesByPatientSince(@Param("patientId") Long patientId,
                                         @Param("from") LocalDateTime from);

    @Select("SELECT COUNT(*) FROM ai_message WHERE role = 'user' AND conversation_id = #{conversationId}")
    int countUserTurns(@Param("conversationId") Long conversationId);

    @Select("""
            SELECT intent, COUNT(*) AS cnt
            FROM ai_message
            WHERE role = 'assistant' AND intent IS NOT NULL AND created_at >= #{from}
            GROUP BY intent
            ORDER BY cnt DESC
            """)
    List<Map<String, Object>> intentDistribution(@Param("from") LocalDateTime from);

    @Select("""
            SELECT provider, COUNT(*) AS cnt
            FROM ai_message
            WHERE role = 'assistant' AND provider IS NOT NULL AND created_at >= #{from}
            GROUP BY provider
            """)
    List<Map<String, Object>> providerDistribution(@Param("from") LocalDateTime from);

    @Select("""
            SELECT AVG(latency_ms) AS avg_latency, AVG(first_token_ms) AS avg_ttft,
                   MAX(latency_ms) AS max_latency, COUNT(*) AS cnt
            FROM ai_message
            WHERE role = 'assistant' AND created_at >= #{from}
            """)
    Map<String, Object> latencyStats(@Param("from") LocalDateTime from);

    @Select("""
            SELECT SUM(prompt_tokens) AS prompt_tokens, SUM(completion_tokens) AS completion_tokens
            FROM ai_message
            WHERE created_at >= #{from}
            """)
    Map<String, Object> tokenStats(@Param("from") LocalDateTime from);
}
