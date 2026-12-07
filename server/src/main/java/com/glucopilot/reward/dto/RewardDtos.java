package com.glucopilot.reward.dto;

import com.glucopilot.common.api.PageResult;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 积分商城模块的出入参定义。
 *
 * <p>字段对齐 {@code docs/api.md} 第 5 节（患者端积分商城）与第 8.7 节（商城运营）。</p>
 */
public final class RewardDtos {

    private RewardDtos() {
    }

    /**
     * 积分总览：余额 + 流水分页。
     *
     * <p>为了完全贴合契约里的 {@code {"balance":320,"records":[...]}}，
     * 这里把分页字段平铺到同一层，而不是嵌一个 {@code PageResult}（否则会出现 records 套 records）。</p>
     */
    public record PointsVO(
            int balance,
            List<PointsRecordVO> records,
            long total,
            long page,
            long size,
            long pages) {

        public static PointsVO of(int balance, PageResult<PointsRecordVO> result) {
            return new PointsVO(balance, result.records(), result.total(), result.page(),
                    result.size(), result.pages());
        }
    }

    /** 积分流水视图。 */
    public record PointsRecordVO(
            Long id,
            Integer changeAmount,
            Integer balanceAfter,
            String eventType,
            String remark,
            LocalDateTime createdAt) {
    }

    /**
     * 商品视图。
     *
     * @param soldOut 库存为 0 时置 true；前端据此把按钮置灰，而不是把商品从列表里抹掉
     */
    public record MallItemVO(
            Long id,
            String name,
            String description,
            String image,
            Integer pointsCost,
            Integer stock,
            Integer exchanged,
            String category,
            Integer status,
            boolean soldOut) {
    }

    /** 兑换入参；quantity 缺省按 1 件处理。 */
    public record ExchangeReq(
            @Min(value = 1, message = "兑换数量至少为 1")
            @Max(value = 99, message = "单次最多兑换 99 件")
            Integer quantity,

            @NotBlank(message = "收货人不能为空")
            @Size(max = 64, message = "收货人姓名最多 64 个字符")
            String receiver,

            @NotBlank(message = "手机号不能为空")
            @Pattern(regexp = "1[3-9]\\d{9}", message = "手机号格式不正确")
            String phone,

            @NotBlank(message = "收货地址不能为空")
            @Size(max = 255, message = "收货地址最多 255 个字符")
            String address) {
    }

    /** 兑换结果：订单号、消耗积分、扣减后余额。 */
    public record ExchangeResp(String orderNo, Integer pointsCost, Integer balanceAfter) {
    }

    /** 兑换订单视图。 */
    public record OrderVO(
            Long id,
            String orderNo,
            Long patientId,
            Long itemId,
            String itemName,
            Integer pointsCost,
            Integer quantity,
            String status,
            String receiver,
            String phone,
            String address,
            LocalDateTime createdAt) {
    }

    /** 运营端新增/编辑商品。status 缺省按上架（1）处理。 */
    public record MallItemUpsertReq(
            @NotBlank(message = "商品名称不能为空")
            @Size(max = 64, message = "商品名称最多 64 个字符")
            String name,

            @Size(max = 255, message = "商品描述最多 255 个字符")
            String description,

            @Size(max = 255, message = "商品图片地址最多 255 个字符")
            String image,

            @NotNull(message = "所需积分不能为空")
            @Min(value = 1, message = "所需积分至少为 1")
            Integer pointsCost,

            @NotNull(message = "库存不能为空")
            @Min(value = 0, message = "库存不能为负数")
            Integer stock,

            @Size(max = 32, message = "分类最多 32 个字符")
            String category,

            @Min(value = 0, message = "状态仅支持 0（下架）/ 1（上架）")
            @Max(value = 1, message = "状态仅支持 0（下架）/ 1（上架）")
            Integer status) {
    }

    /** 运营端订单状态流转入参：SHIPPED / COMPLETED / CANCELLED。 */
    public record OrderStatusReq(
            @NotBlank(message = "目标状态不能为空")
            @Pattern(regexp = "SHIPPED|COMPLETED|CANCELLED",
                    message = "状态仅支持 SHIPPED / COMPLETED / CANCELLED")
            String status) {
    }
}
