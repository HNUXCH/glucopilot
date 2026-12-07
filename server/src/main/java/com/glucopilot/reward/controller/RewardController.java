package com.glucopilot.reward.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.reward.dto.RewardDtos;
import com.glucopilot.reward.service.MallService;
import com.glucopilot.reward.service.PointsService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 患者端 —— 积分与商城。
 *
 * <p>契约见 {@code docs/api.md} 第 5 节。患者身份一律从 Token 上下文取，
 * 请求体里不接受 patientId，从根上避免「改个参数就能看别人积分」。</p>
 */
@RestController
@RequestMapping("/api/v1/reward")
public class RewardController {

    private final PointsService pointsService;
    private final MallService mallService;

    public RewardController(PointsService pointsService, MallService mallService) {
        this.pointsService = pointsService;
        this.mallService = mallService;
    }

    /** 积分总览：余额 + 流水分页。 */
    @GetMapping("/points")
    public ApiResponse<RewardDtos.PointsVO> points(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        Long patientId = UserContext.requirePatientId();
        PageResult<RewardDtos.PointsRecordVO> records = pointsService.records(patientId, page, size);
        return ApiResponse.ok(RewardDtos.PointsVO.of(pointsService.balance(patientId), records));
    }

    /** 在售商品列表（库存为 0 也会返回，用 soldOut 标记）。 */
    @GetMapping("/mall")
    public ApiResponse<List<RewardDtos.MallItemVO>> mall() {
        UserContext.requirePatientId();
        return ApiResponse.ok(mallService.listItems());
    }

    /** 积分兑换。 */
    @PostMapping("/mall/{id}/exchange")
    public ApiResponse<RewardDtos.ExchangeResp> exchange(
            @PathVariable Long id,
            @Valid @RequestBody RewardDtos.ExchangeReq req) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(mallService.exchange(patientId, id, req));
    }

    /** 我的兑换订单。 */
    @GetMapping("/orders")
    public ApiResponse<PageResult<RewardDtos.OrderVO>> orders(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(mallService.orders(patientId, page, size));
    }
}
