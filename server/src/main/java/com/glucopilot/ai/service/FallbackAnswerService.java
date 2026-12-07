package com.glucopilot.ai.service;

import com.glucopilot.glucose.entity.GlucoseReading;
import com.glucopilot.glucose.mapper.GlucoseReadingMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * AI 服务不可用时的本地降级回答。
 *
 * <p>设计目标：<b>宁可给出一段朴素但正确、带免责声明的结构化建议，
 * 也不要让用户对着转圈的 loading 干等</b>。</p>
 *
 * <p>实现上用本地规则 + 数据库真实数据拼装，不依赖任何外部服务，
 * 因此即使 Python 侧整体宕机，患者端仍然可用。</p>
 */
@Slf4j
@Service
public class FallbackAnswerService {

    private static final String DISCLAIMER = "\n\n> 以上内容由 GlucoPilot 规则引擎基于你的血糖记录生成，仅供参考，不能替代医生诊断。如有不适请及时就医。";

    private final GlucoseReadingMapper readingMapper;

    public FallbackAnswerService(GlucoseReadingMapper readingMapper) {
        this.readingMapper = readingMapper;
    }

    public String answer(Long patientId, String question) {
        StringBuilder sb = new StringBuilder();
        sb.append("糖糖暂时无法连接智能服务，先给你一份基于你近期数据的快速参考：\n\n");

        try {
            LocalDateTime from = LocalDateTime.now().minusDays(7);
            BigDecimal avg = readingMapper.avgSince(patientId, from);
            List<GlucoseReading> recent = readingMapper.selectRecent(patientId, 5);

            if (avg != null) {
                sb.append("**近 7 天平均血糖**：").append(avg.setScale(1, RoundingMode.HALF_UP)).append(" mmol/L\n");
            }
            if (!recent.isEmpty()) {
                GlucoseReading latest = recent.get(0);
                sb.append("**最近一次测量**：")
                        .append(latest.getValue().setScale(1, RoundingMode.HALF_UP)).append(" mmol/L（")
                        .append(periodLabel(latest.getPeriod())).append("）\n");
            }
            sb.append('\n');
        } catch (Exception ex) {
            log.warn("降级回答读取血糖数据失败: {}", ex.getMessage());
        }

        String q = question == null ? "" : question;
        if (q.contains("低血糖") || q.contains("头晕") || q.contains("出冷汗")) {
            sb.append("**如果出现低血糖症状**：立即进食 15g 快速吸收碳水（约半杯果汁 / 3 块方糖 / 4 片葡萄糖片），"
                    + "15 分钟后复测；若仍低于 3.9 mmol/L，重复一次并尽快联系医生。\n");
        } else if (q.contains("吃") || q.contains("饮食") || q.contains("主食")) {
            sb.append("**饮食建议**：主食优先选择低 GI 的杂粮、燕麦、豆类，占一餐的 1/4；"
                    + "蔬菜占 1/2；优质蛋白占 1/4。进餐顺序建议「先菜后肉再主食」，有助于降低餐后血糖峰值。\n");
        } else if (q.contains("运动") || q.contains("锻炼")) {
            sb.append("**运动建议**：每周累计 150 分钟中等强度有氧（快走、游泳、骑车），"
                    + "分 3~5 次完成；餐后 1 小时运动 20 分钟对控制餐后血糖最有效。"
                    + "避免空腹运动，随身携带糖果。\n");
        } else if (q.contains("药") || q.contains("胰岛") || q.contains("剂量")) {
            sb.append("**用药提醒**：任何药物剂量调整都必须由你的主治医生决定，"
                    + "请不要自行增减药量。你可以把近期的血糖记录导出后带给医生评估。\n");
        } else {
            sb.append("**通用建议**：保持规律监测（空腹 + 餐后 2 小时）、规律作息、控制体重，"
                    + "并把每次异常记录备注清楚，方便复诊时给医生看。\n");
        }

        sb.append(CONTACT_HINT);
        sb.append(DISCLAIMER);
        return sb.toString();
    }

    private static final String CONTACT_HINT =
            "\n> 智能服务恢复后会自动启用完整能力（知识库检索 + 个性化分析），届时可以再问我一次。\n";

    private static String periodLabel(String period) {
        if (period == null) {
            return "随机";
        }
        return switch (period) {
            case "FASTING" -> "空腹";
            case "BREAKFAST_2H" -> "早餐后 2h";
            case "LUNCH_2H" -> "午餐后 2h";
            case "DINNER_2H" -> "晚餐后 2h";
            case "BEDTIME" -> "睡前";
            case "NIGHT" -> "夜间";
            default -> "随机";
        };
    }
}
