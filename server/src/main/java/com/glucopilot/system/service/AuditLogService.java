package com.glucopilot.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.security.AuthPrincipal;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.common.web.TraceIds;
import com.glucopilot.system.entity.AuditLog;
import com.glucopilot.system.mapper.AuditLogMapper;
import java.time.LocalDateTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 运营操作审计。
 *
 * <p>所有「写」类运营操作（审核、删除、改配置、解绑设备）都应留痕，
 * 满足医疗器械类数据合规要求。写日志失败不能影响主业务，因此内部吞掉异常。</p>
 */
@Slf4j
@Service
public class AuditLogService {

    private final AuditLogMapper auditLogMapper;

    public AuditLogService(AuditLogMapper auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
    }

    public void record(String action, String resource, String detail) {
        try {
            AuthPrincipal principal = UserContext.get();
            AuditLog log = new AuditLog();
            log.setActorType(principal == null ? "SYSTEM" : principal.type().name());
            log.setActorId(principal == null ? null : principal.id());
            log.setActorName(principal == null ? "system" : principal.name());
            log.setAction(action);
            log.setResource(resource);
            log.setDetail(detail != null && detail.length() > 1000 ? detail.substring(0, 1000) : detail);
            log.setTraceId(TraceIds.current());
            log.setCreatedAt(LocalDateTime.now());
            auditLogMapper.insert(log);
        } catch (Exception ex) {
            log.warn("写入审计日志失败: {}", ex.getMessage());
        }
    }

    /**
     * 分页查询审计日志，按时间倒序。
     *
     * @param page    页码，从 1 开始
     * @param size    每页条数，最大 100
     * @param keyword 关键字，模糊匹配操作、资源、操作人与详情，可为空
     * @return 审计日志分页
     */
    public PageResult<AuditLog> page(int page, int size, String keyword) {
        long current = Math.max(page, 1);
        long pageSize = Math.min(Math.max(size, 1), 100);

        LambdaQueryWrapper<AuditLog> wrapper = new LambdaQueryWrapper<AuditLog>()
                .orderByDesc(AuditLog::getCreatedAt)
                .orderByDesc(AuditLog::getId);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(AuditLog::getAction, kw)
                    .or().like(AuditLog::getResource, kw)
                    .or().like(AuditLog::getActorName, kw)
                    .or().like(AuditLog::getDetail, kw));
        }

        Page<AuditLog> result = auditLogMapper.selectPage(new Page<>(current, pageSize), wrapper);
        return PageResult.of(result);
    }
}
