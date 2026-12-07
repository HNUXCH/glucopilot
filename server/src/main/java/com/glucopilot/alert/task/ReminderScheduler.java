package com.glucopilot.alert.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.glucopilot.alert.entity.Reminder;
import com.glucopilot.alert.mapper.ReminderMapper;
import com.glucopilot.alert.service.AlertService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 测糖提醒定时扫描器。
 *
 * <p>每分钟整点触发一次，筛选条件：</p>
 * <ul>
 *   <li>{@code enabled = 1}；</li>
 *   <li>{@code remind_time} 的时、分与当前时间一致（即落在 [now, now+1min) 区间）；</li>
 *   <li>今天星期几包含在 {@code weekdays} 中；</li>
 *   <li>{@code last_fired} 不是今天，避免同一天重复推送。</li>
 * </ul>
 *
 * <p>真实项目在此处接入微信订阅消息 / APNs 推送；演示环境用日志模拟，
 * 同时写一条 {@code REMINDER} 类型的站内信（失败不影响后续提醒）。</p>
 */
@Slf4j
@Component
public class ReminderScheduler {

    private final ReminderMapper reminderMapper;
    private final AlertService alertService;

    public ReminderScheduler(ReminderMapper reminderMapper, AlertService alertService) {
        this.reminderMapper = reminderMapper;
        this.alertService = alertService;
    }

    /**
     * 每分钟扫描一次待推送提醒。
     *
     * <p>定时任务线程中的异常不会有人处理，因此这里做了双层 try-catch：
     * 单条提醒失败不影响同批其他提醒，整批失败也不会让调度线程退出。</p>
     */
    @Scheduled(cron = "0 * * * * ?")
    public void scanAndPush() {
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        int weekday = today.getDayOfWeek().getValue();

        try {
            // 只取「启用且今天还没推送过」的提醒，星期与时分在 Java 侧判断，
            // 避免依赖各数据库对 WEEKDAY / DAYOFWEEK 等函数的差异。
            List<Reminder> candidates = reminderMapper.selectList(new LambdaQueryWrapper<Reminder>()
                    .eq(Reminder::getEnabled, 1)
                    .and(w -> w.isNull(Reminder::getLastFired).or().lt(Reminder::getLastFired, today)));

            for (Reminder reminder : candidates) {
                try {
                    if (!matchesTime(reminder, now) || !matchesWeekday(reminder, weekday)) {
                        continue;
                    }

                    // 先落库 last_fired 再推送：即使推送失败，也不会在同一分钟反复触发。
                    reminder.setLastFired(today);
                    reminderMapper.updateById(reminder);

                    log.info("推送测糖提醒: patientId={}, label={}, remindTime={}, weekdays={}",
                            reminder.getPatientId(), reminder.getLabel(), reminder.getRemindTime(), reminder.getWeekdays());

                    alertService.raise(reminder.getPatientId(), "REMINDER", "INFO", "该测血糖啦",
                            String.format("您设置的「%s」提醒时间到了（%s），请按时测量并记录血糖。",
                                    reminder.getLabel(), reminder.getRemindTime()),
                            null, null);
                } catch (Exception ex) {
                    log.error("推送单条测糖提醒失败: id={}, patientId={}", reminder.getId(), reminder.getPatientId(), ex);
                }
            }
        } catch (Exception ex) {
            log.error("测糖提醒扫描任务执行失败", ex);
        }
    }

    /**
     * 判断提醒时间是否落在当前分钟窗口内。
     */
    private boolean matchesTime(Reminder reminder, LocalDateTime now) {
        if (reminder.getRemindTime() == null) {
            return false;
        }
        return reminder.getRemindTime().getHour() == now.getHour()
                && reminder.getRemindTime().getMinute() == now.getMinute();
    }

    /**
     * 判断今天是否在提醒的生效星期内。星期取值：1=周一 ... 7=周日。
     */
    private boolean matchesWeekday(Reminder reminder, int weekday) {
        String weekdays = reminder.getWeekdays();
        if (weekdays == null || weekdays.isBlank()) {
            return true;
        }
        for (String part : weekdays.split(",")) {
            String text = part.trim();
            if (text.length() == 1 && text.charAt(0) - '0' == weekday) {
                return true;
            }
        }
        return false;
    }
}
