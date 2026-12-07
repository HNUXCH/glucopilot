package com.glucopilot.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.ai.entity.AiConversation;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AiConversationMapper extends BaseMapper<AiConversation> {

    @Select("SELECT * FROM ai_conversation WHERE session_id = #{sessionId} AND deleted = 0")
    AiConversation selectBySessionId(@Param("sessionId") String sessionId);

    /** 原子累加计数与 token 消耗，避免「读-改-写」的并发覆盖。 */
    @Update("""
            UPDATE ai_conversation
               SET message_count = message_count + #{messages},
                   total_prompt_tokens = total_prompt_tokens + #{promptTokens},
                   total_completion_tokens = total_completion_tokens + #{completionTokens},
                   last_message_at = #{at},
                   updated_at = #{at}
             WHERE id = #{id}
            """)
    int accumulate(@Param("id") Long id,
                   @Param("messages") int messages,
                   @Param("promptTokens") int promptTokens,
                   @Param("completionTokens") int completionTokens,
                   @Param("at") LocalDateTime at);

    @Select("SELECT COUNT(*) FROM ai_conversation WHERE patient_id = #{patientId} AND deleted = 0")
    long countByPatient(@Param("patientId") Long patientId);
}
