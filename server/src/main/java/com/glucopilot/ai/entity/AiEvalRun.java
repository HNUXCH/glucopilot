package com.glucopilot.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * RAG / Agent 离线评测运行记录。
 *
 * <p>把「评测」纳入工程闭环：每次改动 prompt 或知识库，跑一遍 golden set，
 * 用指标（Recall@K / 忠实度 / 拒答准确率 / 工具调用准确率）判断是否回退。</p>
 */
@Data
@TableName("ai_eval_run")
public class AiEvalRun {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private Integer totalCases;

    private Integer passedCases;

    private BigDecimal recallAtK;

    /** 平均倒数排名：只看首条命中文档的位次，弥补 Recall@K 在小语料上易满分的问题 */
    private BigDecimal mrr;

    private BigDecimal faithfulness;

    private BigDecimal refusalAcc;

    private Long durationMs;

    private String detailJson;

    private LocalDateTime createdAt;
}
