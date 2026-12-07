package com.glucopilot.reward.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.reward.dto.RewardDtos;
import com.glucopilot.reward.service.MallService;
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
 * 运营端 —— 商城运营。
 *
 * <p>契约见 {@code docs/api.md} 第 8.7 节。所有写操作都会写审计日志
 * （谁在什么时候改了商品价格、库存或订单状态）。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/mall")
public class MallAdminController {

    private final MallService mallService;

    public MallAdminController(MallService mallService) {
        this.mallService = mallService;
    }

    /** 商品列表（含下架），可按 status 过滤。 */
    @GetMapping("/items")
    public ApiResponse<List<RewardDtos.MallItemVO>> listItems(
            @RequestParam(required = false) Integer status) {
        UserContext.requireAdminId();
        return ApiResponse.ok(mallService.adminListItems(status));
    }

    /** 新增商品。 */
    @PostMapping("/items")
    public ApiResponse<RewardDtos.MallItemVO> createItem(
            @Valid @RequestBody RewardDtos.MallItemUpsertReq req) {
        UserContext.requireAdminId();
        return ApiResponse.ok(mallService.createItem(req));
    }

    /** 编辑商品（整体覆盖，可选字段可以置空）。 */
    @PutMapping("/items/{id}")
    public ApiResponse<RewardDtos.MallItemVO> updateItem(
            @PathVariable Long id,
            @Valid @RequestBody RewardDtos.MallItemUpsertReq req) {
        UserContext.requireAdminId();
        return ApiResponse.ok(mallService.updateItem(id, req));
    }

    /** 删除商品（逻辑删除，历史订单保留快照）。 */
    @DeleteMapping("/items/{id}")
    public ApiResponse<Void> deleteItem(@PathVariable Long id) {
        UserContext.requireAdminId();
        mallService.deleteItem(id);
        return ApiResponse.ok();
    }

    /** 订单列表（全量，可按状态筛选）。 */
    @GetMapping("/orders")
    public ApiResponse<PageResult<RewardDtos.OrderVO>> orders(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String status) {
        UserContext.requireAdminId();
        return ApiResponse.ok(mallService.adminOrders(status, page, size));
    }

    /** 订单状态流转：CREATED -> SHIPPED -> COMPLETED / CANCELLED。 */
    @PutMapping("/orders/{id}/status")
    public ApiResponse<RewardDtos.OrderVO> updateOrderStatus(
            @PathVariable Long id,
            @Valid @RequestBody RewardDtos.OrderStatusReq req) {
        UserContext.requireAdminId();
        return ApiResponse.ok(mallService.updateOrderStatus(id, req.status()));
    }
}
