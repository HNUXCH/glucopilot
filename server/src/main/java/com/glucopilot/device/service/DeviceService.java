package com.glucopilot.device.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.device.dto.DeviceDtos;
import com.glucopilot.device.entity.Device;
import com.glucopilot.device.entity.DeviceBindLog;
import com.glucopilot.device.mapper.DeviceBindLogMapper;
import com.glucopilot.device.mapper.DeviceMapper;
import com.glucopilot.patient.entity.Patient;
import com.glucopilot.patient.mapper.PatientMapper;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 血糖仪设备生命周期管理。
 *
 * <p>绑定规则（对应原项目的「一台设备只对应一个小程序用户」）：</p>
 * <ul>
 *   <li>一台设备同一时刻只能绑定一个患者；</li>
 *   <li>一个患者同一时刻只能绑定一台设备；</li>
 *   <li>绑定/解绑都写 {@code device_bind_log} 流水，支持追溯。</li>
 * </ul>
 */
@Slf4j
@Service
public class DeviceService {

    private final DeviceMapper deviceMapper;
    private final DeviceBindLogMapper bindLogMapper;
    private final PatientMapper patientMapper;

    public DeviceService(DeviceMapper deviceMapper,
                         DeviceBindLogMapper bindLogMapper,
                         PatientMapper patientMapper) {
        this.deviceMapper = deviceMapper;
        this.bindLogMapper = bindLogMapper;
        this.patientMapper = patientMapper;
    }

    public DeviceDtos.BindStatusVO current(Long patientId) {
        Device device = findByPatient(patientId);
        if (device == null) {
            return new DeviceDtos.BindStatusVO(false, null);
        }
        return new DeviceDtos.BindStatusVO(true, new DeviceDtos.DeviceBriefVO(
                device.getId(), device.getSn(), device.getModel(), String.valueOf(device.getBattery()),
                device.getStatus(),
                device.getLastHeartbeatAt() == null ? null : device.getLastHeartbeatAt().toString()));
    }

    public Device findByPatient(Long patientId) {
        return deviceMapper.selectOne(new LambdaQueryWrapper<Device>()
                .eq(Device::getBoundPatientId, patientId)
                .last("LIMIT 1"));
    }

    @Transactional(rollbackFor = Exception.class)
    public DeviceDtos.DeviceBriefVO bind(Long patientId, String sn) {
        Device existing = findByPatient(patientId);
        if (existing != null) {
            throw new BizException(ErrorCode.PATIENT_HAS_DEVICE);
        }
        Device device = deviceMapper.selectOne(new LambdaQueryWrapper<Device>().eq(Device::getSn, sn.trim()));
        if (device == null) {
            throw new BizException(ErrorCode.DEVICE_NOT_FOUND);
        }
        if (device.getBoundPatientId() != null) {
            throw new BizException(ErrorCode.DEVICE_ALREADY_BOUND);
        }
        if ("FAULT".equals(device.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "该设备处于故障状态，请联系客服");
        }

        // 用条件更新保证并发下同一台设备不会被两个人同时绑定
        int updated = deviceMapper.update(null, new LambdaUpdateWrapper<Device>()
                .eq(Device::getId, device.getId())
                .isNull(Device::getBoundPatientId)
                .set(Device::getBoundPatientId, patientId)
                .set(Device::getStatus, "ONLINE")
                .set(Device::getActivatedAt, LocalDateTime.now())
                .set(Device::getLastHeartbeatAt, LocalDateTime.now())
                .set(Device::getUpdatedAt, LocalDateTime.now()));
        if (updated == 0) {
            throw new BizException(ErrorCode.DEVICE_ALREADY_BOUND);
        }
        writeLog(device.getId(), patientId, "BIND", "patient:" + patientId);

        return new DeviceDtos.DeviceBriefVO(device.getId(), device.getSn(), device.getModel(),
                String.valueOf(device.getBattery()), "ONLINE", LocalDateTime.now().toString());
    }

    @Transactional(rollbackFor = Exception.class)
    public void unbind(Long patientId) {
        Device device = findByPatient(patientId);
        if (device == null) {
            throw new BizException(ErrorCode.CONFLICT, "当前没有绑定设备");
        }
        doUnbind(device, patientId, "patient:" + patientId, "UNBIND");
    }

    private void doUnbind(Device device, Long patientId, String operator, String action) {
        deviceMapper.update(null, new LambdaUpdateWrapper<Device>()
                .eq(Device::getId, device.getId())
                .set(Device::getBoundPatientId, null)
                .set(Device::getStatus, "UNBOUND")
                .set(Device::getUpdatedAt, LocalDateTime.now()));
        writeLog(device.getId(), patientId, action, operator);
    }

    private void writeLog(Long deviceId, Long patientId, String action, String operator) {
        DeviceBindLog log = new DeviceBindLog();
        log.setDeviceId(deviceId);
        log.setPatientId(patientId);
        log.setAction(action);
        log.setOperator(operator);
        log.setCreatedAt(LocalDateTime.now());
        bindLogMapper.insert(log);
    }

    public PageResult<DeviceDtos.DeviceVO> adminPage(String keyword, String status, long page, long size) {
        LambdaQueryWrapper<Device> wrapper = new LambdaQueryWrapper<Device>()
                .eq(StringUtils.hasText(status), Device::getStatus, status)
                .and(StringUtils.hasText(keyword), w -> w
                        .like(Device::getSn, keyword)
                        .or().like(Device::getModel, keyword))
                .orderByDesc(Device::getCreatedAt);
        Page<Device> result = deviceMapper.selectPage(new Page<>(page, size), wrapper);
        return PageResult.of(result, d -> toVO(d, null));
    }

    public DeviceDtos.DeviceVO adminDetail(Long id) {
        Device device = deviceMapper.selectById(id);
        if (device == null) {
            throw BizException.notFound("设备");
        }
        Patient patient = device.getBoundPatientId() == null ? null : patientMapper.selectById(device.getBoundPatientId());
        return toVO(device, patient == null ? null : patient.getNickname());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long adminCreate(DeviceDtos.UpsertReq req) {
        Long exists = deviceMapper.selectCount(new LambdaQueryWrapper<Device>().eq(Device::getSn, req.sn()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.CONFLICT, "设备序列号已存在");
        }
        Device device = new Device();
        device.setSn(req.sn().trim());
        device.setModel(req.model());
        device.setFirmwareVersion(req.firmwareVersion());
        device.setStatus(StringUtils.hasText(req.status()) ? req.status() : "UNBOUND");
        device.setBattery(100);
        device.setTotalUploads(0L);
        device.setRemark(req.remark());
        deviceMapper.insert(device);
        return device.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void adminUpdate(Long id, DeviceDtos.UpsertReq req) {
        Device device = deviceMapper.selectById(id);
        if (device == null) {
            throw BizException.notFound("设备");
        }
        device.setModel(req.model());
        if (StringUtils.hasText(req.firmwareVersion())) {
            device.setFirmwareVersion(req.firmwareVersion());
        }
        if (StringUtils.hasText(req.status())) {
            device.setStatus(req.status());
        }
        device.setRemark(req.remark());
        deviceMapper.updateById(device);
    }

    @Transactional(rollbackFor = Exception.class)
    public void adminDelete(Long id) {
        Device device = deviceMapper.selectById(id);
        if (device == null) {
            throw BizException.notFound("设备");
        }
        if (device.getBoundPatientId() != null) {
            doUnbind(device, device.getBoundPatientId(), "admin", "ADMIN_UNBIND");
        }
        deviceMapper.deleteById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void adminUnbind(Long id) {
        Device device = deviceMapper.selectById(id);
        if (device == null) {
            throw BizException.notFound("设备");
        }
        if (device.getBoundPatientId() == null) {
            throw new BizException(ErrorCode.CONFLICT, "该设备未绑定用户");
        }
        doUnbind(device, device.getBoundPatientId(), "admin", "ADMIN_UNBIND");
    }

    /** 设备心跳上报（演示用，模拟硬件在线状态维护）。 */
    @Transactional(rollbackFor = Exception.class)
    public void heartbeat(String sn, Integer battery) {
        Device device = deviceMapper.selectOne(new LambdaQueryWrapper<Device>().eq(Device::getSn, sn));
        if (device == null) {
            throw new BizException(ErrorCode.DEVICE_NOT_FOUND);
        }
        device.setLastHeartbeatAt(LocalDateTime.now());
        device.setStatus(device.getBoundPatientId() == null ? "UNBOUND" : "ONLINE");
        if (battery != null) {
            device.setBattery(Math.max(0, Math.min(100, battery)));
        }
        deviceMapper.updateById(device);
    }

    public Map<String, Long> statusDistribution() {
        Map<String, Long> map = new HashMap<>();
        deviceMapper.countGroupByStatus().forEach(row ->
                map.put(String.valueOf(row.get("status")), ((Number) row.get("cnt")).longValue()));
        return map;
    }

    public List<Device> listAll() {
        return deviceMapper.selectList(null);
    }

    private DeviceDtos.DeviceVO toVO(Device d, String boundNickname) {
        return new DeviceDtos.DeviceVO(d.getId(), d.getSn(), d.getModel(), d.getFirmwareVersion(), d.getBattery(),
                d.getStatus(),
                d.getLastHeartbeatAt() == null ? null : d.getLastHeartbeatAt().toString(),
                d.getTotalUploads(), boundNickname, d.getBoundPatientId(),
                d.getActivatedAt() == null ? null : d.getActivatedAt().toString(),
                d.getCreatedAt() == null ? null : d.getCreatedAt().toString());
    }
}
