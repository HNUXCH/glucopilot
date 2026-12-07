package com.glucopilot.alert.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.glucopilot.alert.dto.ReminderUpsertReq;
import com.glucopilot.alert.dto.ReminderVO;
import com.glucopilot.alert.entity.Reminder;
import com.glucopilot.alert.mapper.ReminderMapper;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 测糖提醒（原「测血糖闹钟」）业务服务。
 *
 * <p>所有读写都按当前患者做归属隔离，避免越权访问他人提醒。</p>
 */
@Slf4j
@Service
public class ReminderService {

    /** 默认每天生效。 */
    private static final String DEFAULT_WEEKDAYS = "1,2,3,4,5,6,7";

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

    private final ReminderMapper reminderMapper;

    public ReminderService(ReminderMapper reminderMapper) {
        this.reminderMapper = reminderMapper;
    }

    /**
     * 查询当前患者的全部提醒，按提醒时间升序。
     *
     * @param patientId 患者 ID
     * @return 提醒列表
     */
    public List<ReminderVO> list(Long patientId) {
        List<Reminder> reminders = reminderMapper.selectList(new LambdaQueryWrapper<Reminder>()
                .eq(Reminder::getPatientId, patientId)
                .orderByAsc(Reminder::getRemindTime)
                .orderByAsc(Reminder::getId));
        return reminders.stream().map(this::toVO).toList();
    }

    /**
     * 新增提醒，默认启用。
     *
     * @param patientId 患者 ID
     * @param req       新增请求
     * @return 新建的提醒
     */
    @Transactional
    public ReminderVO create(Long patientId, ReminderUpsertReq req) {
        Reminder reminder = new Reminder();
        reminder.setPatientId(patientId);
        reminder.setLabel(req.label().trim());
        reminder.setRemindTime(parseTime(req.remindTime()));
        reminder.setWeekdays(normalizeWeekdays(req.weekdays()));
        reminder.setEnabled(req.enabled() == null || Boolean.TRUE.equals(req.enabled()) ? 1 : 0);
        reminder.setCreatedAt(LocalDateTime.now());
        reminderMapper.insert(reminder);
        log.info("新增测糖提醒: id={}, patientId={}, time={}", reminder.getId(), patientId, reminder.getRemindTime());
        return toVO(reminder);
    }

    /**
     * 更新提醒。{@code enabled} 为空时保持原状态。
     *
     * @param patientId 患者 ID
     * @param id        提醒 ID
     * @param req       更新请求
     * @return 更新后的提醒
     */
    @Transactional
    public ReminderVO update(Long patientId, Long id, ReminderUpsertReq req) {
        Reminder reminder = requireOwned(patientId, id);
        reminder.setLabel(req.label().trim());
        reminder.setRemindTime(parseTime(req.remindTime()));
        reminder.setWeekdays(normalizeWeekdays(req.weekdays()));
        if (req.enabled() != null) {
            reminder.setEnabled(req.enabled() ? 1 : 0);
        }
        reminderMapper.updateById(reminder);
        return toVO(reminder);
    }

    /**
     * 删除提醒（物理删除，reminder 表没有逻辑删除标记）。
     *
     * @param patientId 患者 ID
     * @param id        提醒 ID
     */
    @Transactional
    public void delete(Long patientId, Long id) {
        requireOwned(patientId, id);
        reminderMapper.deleteById(id);
        log.info("删除测糖提醒: id={}, patientId={}", id, patientId);
    }

    /**
     * 启用 / 停用提醒。传入 {@code enabled} 为空时取反当前状态。
     *
     * @param patientId 患者 ID
     * @param id        提醒 ID
     * @param enabled   目标状态，为空表示切换
     * @return 更新后的提醒
     */
    @Transactional
    public ReminderVO toggle(Long patientId, Long id, Boolean enabled) {
        Reminder reminder = requireOwned(patientId, id);
        boolean target = enabled != null ? enabled : !Integer.valueOf(1).equals(reminder.getEnabled());
        reminder.setEnabled(target ? 1 : 0);
        reminderMapper.updateById(reminder);
        log.info("切换测糖提醒状态: id={}, patientId={}, enabled={}", id, patientId, target);
        return toVO(reminder);
    }

    /**
     * 查询并校验提醒归属。
     */
    private Reminder requireOwned(Long patientId, Long id) {
        Reminder reminder = reminderMapper.selectById(id);
        if (reminder == null) {
            throw BizException.notFound("提醒");
        }
        if (!Objects.equals(reminder.getPatientId(), patientId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权操作他人的提醒");
        }
        return reminder;
    }

    private ReminderVO toVO(Reminder reminder) {
        return new ReminderVO(reminder.getId(), reminder.getLabel(), reminder.getRemindTime(),
                reminder.getWeekdays(), Integer.valueOf(1).equals(reminder.getEnabled()));
    }

    /**
     * 严格按 HH:mm 解析提醒时间；格式错误时返回中文业务提示。
     */
    private static LocalTime parseTime(String text) {
        try {
            return LocalTime.parse(text.trim(), TIME_FORMATTER);
        } catch (DateTimeParseException ex) {
            throw new BizException(ErrorCode.BAD_REQUEST, "提醒时间格式必须为 HH:mm，例如 07:00");
        }
    }

    /**
     * 校验并规范化星期集合：仅允许 1-7、英文逗号分隔，去重后升序输出。
     */
    private static String normalizeWeekdays(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_WEEKDAYS;
        }
        TreeSet<Integer> days = new TreeSet<>();
        for (String part : raw.split(",")) {
            String text = part.trim();
            if (text.length() != 1 || text.charAt(0) < '1' || text.charAt(0) > '7') {
                throw new BizException(ErrorCode.BAD_REQUEST, "生效星期只能是 1-7，并使用英文逗号分隔，例如 1,2,3");
            }
            days.add(text.charAt(0) - '0');
        }
        if (days.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "生效星期不能为空");
        }
        return days.stream().map(String::valueOf).collect(Collectors.joining(","));
    }
}
