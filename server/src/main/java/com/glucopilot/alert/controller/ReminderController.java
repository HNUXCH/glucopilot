package com.glucopilot.alert.controller;

import com.glucopilot.alert.dto.ReminderUpsertReq;
import com.glucopilot.alert.dto.ReminderVO;
import com.glucopilot.alert.service.ReminderService;
import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.security.UserContext;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 患者端测糖提醒接口（原「测血糖闹钟」）。
 *
 * <p>对应 {@code docs/api.md} 第 6 节：列表、新增、更新、删除；
 * 另提供 {@code PUT /reminders/{id}/toggle} 用于快捷启停。</p>
 */
@RestController
@RequestMapping("/api/v1/reminders")
public class ReminderController {

    private final ReminderService reminderService;

    public ReminderController(ReminderService reminderService) {
        this.reminderService = reminderService;
    }

    /**
     * 查询当前患者的全部测糖提醒。
     *
     * @return 提醒列表
     */
    @GetMapping
    public ApiResponse<List<ReminderVO>> list() {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(reminderService.list(patientId));
    }

    /**
     * 新增测糖提醒。
     *
     * @param req 提醒内容
     * @return 新建的提醒
     */
    @PostMapping
    public ApiResponse<ReminderVO> create(@Valid @RequestBody ReminderUpsertReq req) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(reminderService.create(patientId, req));
    }

    /**
     * 更新测糖提醒。
     *
     * @param id  提醒 ID
     * @param req 提醒内容
     * @return 更新后的提醒
     */
    @PutMapping("/{id}")
    public ApiResponse<ReminderVO> update(@PathVariable Long id,
                                          @Valid @RequestBody ReminderUpsertReq req) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(reminderService.update(patientId, id, req));
    }

    /**
     * 删除测糖提醒。
     *
     * @param id 提醒 ID
     * @return 空响应
     */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        Long patientId = UserContext.requirePatientId();
        reminderService.delete(patientId, id);
        return ApiResponse.ok();
    }

    /**
     * 启用 / 停用测糖提醒；不传 {@code enabled} 时切换当前状态。
     *
     * @param id      提醒 ID
     * @param enabled 目标状态
     * @return 更新后的提醒
     */
    @PutMapping("/{id}/toggle")
    public ApiResponse<ReminderVO> toggle(@PathVariable Long id,
                                          @RequestParam(required = false) Boolean enabled) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(reminderService.toggle(patientId, id, enabled));
    }
}
