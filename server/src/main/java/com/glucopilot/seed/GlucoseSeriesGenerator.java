package com.glucopilot.seed;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 演示数据生成器（纯算法，无状态）。
 *
 * <p>生成符合临床特征的血糖序列：</p>
 * <ul>
 *   <li>空腹血糖基线按患者「控制水平」分档（良好 5.4~6.4 / 一般 6.5~7.8 / 较差 7.9~9.2）</li>
 *   <li>餐后 2 小时出现峰值，增幅 1.8~4.6 mmol/L，并与基线负相关（基线越高增幅越大）</li>
 *   <li>叠加日间随机波动、每周节律（周末略高）与长期漂移</li>
 *   <li>按概率注入低血糖事件（夜间/空腹），用于触发预警与演示「低血糖识别」</li>
 * </ul>
 *
 * <p>使用固定随机种子保证每次初始化结果可复现。</p>
 */
final class GlucoseSeriesGenerator {

    /** 测量时点：空腹、早餐后、午餐后、晚餐后 */
    private static final LocalTime[] SLOTS = {
            LocalTime.of(7, 10), LocalTime.of(9, 40), LocalTime.of(13, 40), LocalTime.of(19, 50)
    };
    private static final String[] PERIODS = {"FASTING", "BREAKFAST_2H", "LUNCH_2H", "DINNER_2H"};

    private GlucoseSeriesGenerator() {
    }

    /**
     * 生成一名患者最近 {@code days} 天的血糖记录。
     *
     * @param seed       随机种子（不同患者不同）
     * @param control    控制水平 0=良好 1=一般 2=较差
     * @param hypoRate   每日发生低血糖的概率
     */
    static List<Reading> generate(long seed, int control, double hypoRate, int days, LocalDate today) {
        Random random = new Random(seed);
        double baseFasting = switch (control) {
            case 0 -> 5.7 + random.nextDouble() * 0.8;
            case 1 -> 6.6 + random.nextDouble() * 1.1;
            default -> 8.0 + random.nextDouble() * 1.2;
        };
        double ppAmplitude = switch (control) {
            case 0 -> 1.9 + random.nextDouble() * 1.2;
            case 1 -> 2.6 + random.nextDouble() * 1.6;
            default -> 3.4 + random.nextDouble() * 1.2;
        };

        List<Reading> result = new ArrayList<>(days * 4);
        for (int d = days - 1; d >= 0; d--) {
            LocalDate date = today.minusDays(d);
            // 长期轻微漂移，模拟体重/用药调整带来的趋势变化
            double drift = Math.sin((days - d) / 18.0) * 0.45;
            // 周末略高
            boolean weekend = date.getDayOfWeek().getValue() >= 6;
            double weekendFactor = weekend ? 0.35 : 0;

            for (int s = 0; s < SLOTS.length; s++) {
                double value;
                if (s == 0) {
                    value = baseFasting + drift + weekendFactor + gauss(random) * 0.45;
                } else {
                    double amplitude = ppAmplitude + drift * 0.6 + weekendFactor + gauss(random) * 0.6;
                    value = baseFasting + amplitude;
                }

                // 低血糖事件：主要发生在空腹或晚餐后长时间未进食
                if (random.nextDouble() < hypoRate && (s == 0 || s == 3)) {
                    value = 3.0 + random.nextDouble() * 0.85;
                }

                value = clamp(value, 2.6, 19.5);
                LocalDateTime measuredAt = LocalDateTime.of(date, SLOTS[s].plusMinutes(random.nextInt(25) - 12));
                result.add(new Reading(round1(value), measuredAt, PERIODS[s]));
            }
        }
        return result;
    }

    private static double gauss(Random random) {
        // Box-Muller，避免 Random.nextGaussian 在某些 JDK 上的实现差异
        double u1 = Math.max(random.nextDouble(), 1e-9);
        double u2 = random.nextDouble();
        return Math.sqrt(-2 * Math.log(u1)) * Math.cos(2 * Math.PI * u2);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static BigDecimal round1(double v) {
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP);
    }

    record Reading(BigDecimal value, LocalDateTime measuredAt, String period) {
    }
}
