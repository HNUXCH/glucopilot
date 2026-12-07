package com.glucopilot.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.glucopilot.ai.entity.AiEvalRun;
import com.glucopilot.ai.mapper.AiEvalRunMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * RAG / Agent 评测服务。
 *
 * <p>把评测做成「一键触发 → 结果入库 → 管理端可视化」的闭环，
 * 这样每次调整 prompt、切分策略或知识库内容，都能用同一把尺子衡量是否变好。</p>
 */
@Slf4j
@Service
public class AiEvalService {

    private final AiClient aiClient;
    private final AiEvalRunMapper evalRunMapper;

    public AiEvalService(AiClient aiClient, AiEvalRunMapper evalRunMapper) {
        this.aiClient = aiClient;
        this.evalRunMapper = evalRunMapper;
    }

    public AiEvalRun runGoldenSet(String name) {
        AiEvalRun run = new AiEvalRun();
        run.setName(name == null || name.isBlank() ? "golden-set-" + LocalDateTime.now().toLocalDate() : name);
        run.setCreatedAt(LocalDateTime.now());

        try {
            JsonNode resp = aiClient.postJson("/v1/eval/run", Map.of());
            run.setTotalCases(resp.path("total").asInt(0));
            run.setPassedCases(resp.path("passed").asInt(0));
            run.setRecallAtK(decimal(resp.path("recallAtK").asDouble(0)));
            run.setMrr(decimal(resp.path("mrr").asDouble(0)));
            run.setFaithfulness(decimal(resp.path("faithfulness").asDouble(0)));
            run.setRefusalAcc(decimal(resp.path("refusalAcc").asDouble(0)));
            run.setDurationMs(resp.path("durationMs").asLong(0));
            run.setDetailJson(resp.path("cases").toString());
        } catch (Exception ex) {
            log.warn("评测执行失败: {}", ex.getMessage());
            run.setTotalCases(0);
            run.setPassedCases(0);
            run.setRecallAtK(BigDecimal.ZERO);
            run.setMrr(BigDecimal.ZERO);
            run.setFaithfulness(BigDecimal.ZERO);
            run.setRefusalAcc(BigDecimal.ZERO);
            run.setDurationMs(0L);
            run.setDetailJson("{\"error\":\"" + ex.getMessage() + "\"}");
        }
        evalRunMapper.insert(run);
        return run;
    }

    public Page<AiEvalRun> page(long page, long size) {
        return evalRunMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<AiEvalRun>().orderByDesc(AiEvalRun::getCreatedAt));
    }

    public AiEvalRun latest() {
        return evalRunMapper.selectOne(new LambdaQueryWrapper<AiEvalRun>()
                .orderByDesc(AiEvalRun::getCreatedAt).last("LIMIT 1"));
    }

    private BigDecimal decimal(double v) {
        return BigDecimal.valueOf(v).setScale(4, java.math.RoundingMode.HALF_UP);
    }
}
