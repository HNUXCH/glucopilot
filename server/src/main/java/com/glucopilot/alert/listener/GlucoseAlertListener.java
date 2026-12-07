package com.glucopilot.alert.listener;

import com.glucopilot.alert.mapper.AlertMapper;
import com.glucopilot.alert.service.AlertService;
import com.glucopilot.common.event.GlucoseRecordedEvent;
import com.glucopilot.glucose.entity.GlucoseReading;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 血糖记录规则引擎。
 *
 * <p>监听 {@link GlucoseRecordedEvent}，按以下规则产生健康预警：</p>
 * <ol>
 *   <li>低血糖：{@code value < 3.9}，其中 {@code value < 3.0} 为 HIGH，否则 MEDIUM；</li>
 *   <li>高血糖：{@code value > 13.9} 为 HIGH；{@code 10.0 < value <= 13.9} 为 LOW；</li>
 *   <li>快速下降：与上一条记录相隔不超过 4 小时且下降幅度 ≥ 2.5 mmol/L，为 MEDIUM。</li>
 * </ol>
 *
 * <p>监听器异步执行，且整段逻辑用 try-catch 包裹：任何异常只记日志，绝不回传主流程，
 * 避免因预警模块故障导致血糖记录接口失败。</p>
 */
@Slf4j
@Component
public class GlucoseAlertListener {

    /** 低血糖阈值 mmol/L。 */
    private static final BigDecimal HYPO_THRESHOLD = new BigDecimal("3.9");

    /** 严重低血糖阈值 mmol/L。 */
    private static final BigDecimal SEVERE_HYPO_THRESHOLD = new BigDecimal("3.0");

    /** 高血糖阈值 mmol/L。 */
    private static final BigDecimal HYPER_THRESHOLD = new BigDecimal("10.0");

    /** 显著高血糖阈值 mmol/L。 */
    private static final BigDecimal SEVERE_HYPER_THRESHOLD = new BigDecimal("13.9");

    /** 快速下降判定幅度 mmol/L。 */
    private static final BigDecimal RAPID_DROP_DELTA = new BigDecimal("2.5");

    /** 快速下降判定的最大时间间隔（小时）。 */
    private static final long RAPID_DROP_MAX_HOURS = 4L;

    private static final String TYPE_HYPO = "HYPO";
    private static final String TYPE_HYPER = "HYPER";
    private static final String TYPE_RAPID_DROP = "RAPID_DROP";

    private final AlertService alertService;
    private final AlertMapper alertMapper;

    public GlucoseAlertListener(AlertService alertService, AlertMapper alertMapper) {
        this.alertService = alertService;
        this.alertMapper = alertMapper;
    }

    /**
     * 异步处理血糖记录事件。方法内部吞掉全部异常，保证事件发布方不受影响。
     *
     * @param event 血糖记录领域事件
     */
    @Async
    @EventListener
    public void onGlucoseRecorded(GlucoseRecordedEvent event) {
        try {
            if (event == null || event.patientId() == null || event.value() == null) {
                return;
            }

            BigDecimal value = event.value();
            LocalDateTime measuredAt = event.measuredAt() == null ? LocalDateTime.now() : event.measuredAt();

            evaluateAcuteGlucose(event, value);
            evaluateRapidDrop(event, value, measuredAt);
        } catch (Exception ex) {
            // 异步线程中的异常不会被请求线程感知，这里必须自行兜底。
            log.error("处理血糖预警事件失败: patientId={}, readingId={}, value={}",
                    event == null ? null : event.patientId(),
                    event == null ? null : event.readingId(),
                    event == null ? null : event.value(), ex);
        }
    }

    /**
     * 单次低血糖 / 高血糖判定。
     */
    private void evaluateAcuteGlucose(GlucoseRecordedEvent event, BigDecimal value) {
        if (value.compareTo(HYPO_THRESHOLD) < 0) {
            boolean severe = value.compareTo(SEVERE_HYPO_THRESHOLD) < 0;
            String severity = severe ? "HIGH" : "MEDIUM";
            String title = severe ? "严重低血糖预警" : "检测到低血糖";
            String message = severe
                    ? String.format(Locale.ROOT,
                    "本次血糖 %s mmol/L，已低于 3.0 mmol/L，存在意识障碍风险。请立即补充 15-20g 快速碳水（如 200ml 果汁或 5-6 块方糖），并请身边人协助观察；若出现昏迷、抽搐，切勿强行喂食，立即拨打 120。",
                    formatValue(value))
                    : String.format(Locale.ROOT,
                    "本次血糖 %s mmol/L，低于 3.9 mmol/L。请立即补充 15g 快速碳水（如 150ml 果汁、3-4 块方糖），15 分钟后复测；若仍低于 3.9 mmol/L 或出现心悸、出汗、意识模糊，请立即就医。",
                    formatValue(value));
            alertService.raise(event.patientId(), TYPE_HYPO, severity, title, message,
                    event.readingId(), value);
            return;
        }

        if (value.compareTo(SEVERE_HYPER_THRESHOLD) > 0) {
            String message = String.format(Locale.ROOT,
                    "本次血糖 %s mmol/L，显著高于目标范围（>13.9 mmol/L）。请多饮水、暂停剧烈运动，按医嘱使用胰岛素或降糖药，2 小时后复测；若伴恶心、呕吐、腹痛或呼吸有烂苹果味，请立即就医排查酮症酸中毒。",
                    formatValue(value));
            alertService.raise(event.patientId(), TYPE_HYPER, "HIGH", "检测到高血糖", message,
                    event.readingId(), value);
            return;
        }

        if (value.compareTo(HYPER_THRESHOLD) > 0) {
            String message = String.format(Locale.ROOT,
                    "本次血糖 %s mmol/L，高于餐后目标上限 10.0 mmol/L。建议回顾本次饮食与用药，适量饮水并适度活动，下一餐注意控制精制碳水；若持续偏高，请咨询医生调整方案。",
                    formatValue(value));
            alertService.raise(event.patientId(), TYPE_HYPER, "LOW", "血糖偏高提醒", message,
                    event.readingId(), value);
        }
    }

    /**
     * 连续下降过快判定：取该患者最近两条记录，若时间间隔 ≤ 4 小时且降幅 ≥ 2.5 mmol/L，则预警。
     *
     * <p>事件可能在血糖记录事务提交前发布，因此需要兼容「刚写入的记录尚不可见」的情况：
     * 若最近一条就是当前记录则取第二条作为对比，否则以最近一条历史记录作为对比。</p>
     */
    private void evaluateRapidDrop(GlucoseRecordedEvent event, BigDecimal value, LocalDateTime measuredAt) {
        List<GlucoseReading> recent = alertMapper.selectRecentReadings(event.patientId(), 2);
        if (recent == null || recent.isEmpty()) {
            return;
        }

        GlucoseReading previous = resolvePreviousReading(recent, event.readingId());
        if (previous == null || previous.getValue() == null || previous.getMeasuredAt() == null) {
            return;
        }
        if (!measuredAt.isAfter(previous.getMeasuredAt())) {
            return;
        }

        Duration gap = Duration.between(previous.getMeasuredAt(), measuredAt);
        if (gap.compareTo(Duration.ofHours(RAPID_DROP_MAX_HOURS)) > 0) {
            return;
        }
        long minutes = gap.toMinutes();

        BigDecimal drop = previous.getValue().subtract(value);
        if (drop.compareTo(RAPID_DROP_DELTA) < 0) {
            return;
        }

        String message = String.format(Locale.ROOT,
                "血糖在 %d 分钟内由 %s mmol/L 降至 %s mmol/L，降幅达 %s mmol/L。请警惕低血糖发生，立即补充少量碳水并于 15 分钟后复测，暂缓空腹运动。",
                minutes, formatValue(previous.getValue()), formatValue(value), formatValue(drop));
        alertService.raise(event.patientId(), TYPE_RAPID_DROP, "MEDIUM", "血糖下降过快", message,
                event.readingId(), value);
    }

    /**
     * 从最近记录中挑选用于对比的上一条记录。
     */
    private GlucoseReading resolvePreviousReading(List<GlucoseReading> recent, Long currentReadingId) {
        GlucoseReading first = recent.get(0);
        if (currentReadingId != null && currentReadingId.equals(first.getId())) {
            return recent.size() > 1 ? recent.get(1) : null;
        }
        return first;
    }

    private static String formatValue(BigDecimal value) {
        return value.setScale(1, RoundingMode.HALF_UP).toPlainString();
    }
}
