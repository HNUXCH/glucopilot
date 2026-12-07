package com.glucopilot.reward.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.reward.dto.RewardDtos;
import com.glucopilot.reward.entity.ExchangeOrder;
import com.glucopilot.reward.entity.MallItem;
import com.glucopilot.reward.mapper.ExchangeOrderMapper;
import com.glucopilot.reward.mapper.MallItemMapper;
import com.glucopilot.system.service.AuditLogService;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 积分商城服务：商品浏览、兑换下单、订单流转、商品运营。
 *
 * <h3>兑换为什么是这个顺序</h3>
 * <pre>
 *   生成订单号 -> 原子扣库存 -> 原子扣积分 -> 写订单
 * </pre>
 * 库存和积分都靠「单条 UPDATE + WHERE 条件」完成校验，任何一步失败都抛异常回滚整个事务，
 * 不会出现「扣了积分没货」或「发了货没扣分」。
 *
 * <h3>并发与幂等</h3>
 * <ul>
 *   <li>超卖：{@code deductStock} 的 {@code WHERE stock >= quantity} 由数据库行锁保证；</li>
 *   <li>重复扣分：订单号即积分流水的幂等键，重试不会二次扣分；</li>
 *   <li>重复取消：订单状态用 CAS（带 {@code status = 原状态} 条件的 UPDATE）推进，
 *       并发取消只有一个能成功，库存不会被加回两次；</li>
 *   <li>加锁顺序统一为「商品行 → 患者行」，与其它积分入口保持一致，避免交叉死锁。</li>
 * </ul>
 */
@Slf4j
@Service
public class MallService {

    private static final String ORDER_CREATED = "CREATED";
    private static final String ORDER_SHIPPED = "SHIPPED";
    private static final String ORDER_COMPLETED = "COMPLETED";
    private static final String ORDER_CANCELLED = "CANCELLED";

    /**
     * 订单状态机：只允许图中列出的迁移。
     *
     * <p>CREATED -> SHIPPED -> COMPLETED 是正常履约；
     * 取消（CANCELLED）允许在「未完成」前发生，用于缺货/售后，
     * 取消时会回滚库存并退还积分。终态不允许再变更。</p>
     */
    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
            ORDER_CREATED, Set.of(ORDER_SHIPPED, ORDER_CANCELLED),
            ORDER_SHIPPED, Set.of(ORDER_COMPLETED, ORDER_CANCELLED),
            ORDER_COMPLETED, Set.of(),
            ORDER_CANCELLED, Set.of());

    private static final DateTimeFormatter ORDER_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final long DEFAULT_PAGE_SIZE = 10L;
    private static final long MAX_PAGE_SIZE = 100L;

    private final MallItemMapper mallItemMapper;
    private final ExchangeOrderMapper exchangeOrderMapper;
    private final PointsService pointsService;
    private final AuditLogService auditLogService;

    public MallService(MallItemMapper mallItemMapper,
                       ExchangeOrderMapper exchangeOrderMapper,
                       PointsService pointsService,
                       AuditLogService auditLogService) {
        this.mallItemMapper = mallItemMapper;
        this.exchangeOrderMapper = exchangeOrderMapper;
        this.pointsService = pointsService;
        this.auditLogService = auditLogService;
    }

    // ==================================================================
    // 患者端
    // ==================================================================

    /**
     * 在售商品列表。
     *
     * <p>只查 {@code status = 1}；库存为 0 的商品依然展示（{@code soldOut = true}），
     * 让用户知道「这个礼品存在但暂时没货」，比直接消失的体验更好。</p>
     */
    public List<RewardDtos.MallItemVO> listItems() {
        List<MallItem> items = mallItemMapper.selectList(new LambdaQueryWrapper<MallItem>()
                .eq(MallItem::getStatus, 1)
                .orderByAsc(MallItem::getPointsCost)
                .orderByAsc(MallItem::getId));
        return items.stream().map(MallService::toItemVO).toList();
    }

    /**
     * 积分兑换。
     *
     * @return 订单号、消耗积分、扣减后余额
     */
    @Transactional
    public RewardDtos.ExchangeResp exchange(Long patientId, Long itemId, RewardDtos.ExchangeReq req) {
        MallItem item = mallItemMapper.selectById(itemId);
        if (item == null) {
            throw BizException.notFound("商品");
        }
        if (item.getStatus() == null || item.getStatus() != 1) {
            throw new BizException(ErrorCode.STOCK_NOT_ENOUGH, "商品已下架");
        }
        int quantity = req.quantity() == null ? 1 : req.quantity();
        long totalPoints = (long) item.getPointsCost() * quantity;
        if (totalPoints <= 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "商品积分配置有误，请联系客服");
        }
        if (totalPoints > Integer.MAX_VALUE) {
            throw new BizException(ErrorCode.BAD_REQUEST, "兑换数量过大");
        }

        // 先拿订单号：它同时是积分流水的幂等键，必须在扣分之前确定
        String orderNo = generateOrderNo();

        // 扣库存：返回 0 说明库存不足或已下架（并发下由 SQL 的 WHERE 条件兜底）
        int stockAffected = mallItemMapper.deductStock(itemId, quantity);
        if (stockAffected == 0) {
            throw new BizException(ErrorCode.STOCK_NOT_ENOUGH);
        }

        // 扣积分：余额不足会抛 POINTS_NOT_ENOUGH，事务回滚把刚扣的库存还回去
        int balanceAfter = pointsService.deduct(patientId, (int) totalPoints,
                PointsService.EVENT_EXCHANGE, orderNo,
                "兑换「" + item.getName() + "」×" + quantity);

        ExchangeOrder order = new ExchangeOrder();
        order.setOrderNo(orderNo);
        order.setPatientId(patientId);
        order.setItemId(itemId);
        // 商品名/单价做快照：商品后续改名或调价，历史订单仍要能还原当时的成交信息
        order.setItemName(item.getName());
        order.setPointsCost((int) totalPoints);
        order.setQuantity(quantity);
        order.setStatus(ORDER_CREATED);
        order.setReceiver(req.receiver().trim());
        order.setPhone(req.phone().trim());
        order.setAddress(req.address().trim());
        exchangeOrderMapper.insert(order);

        log.info("积分兑换成功 orderNo={}, patientId={}, itemId={}, quantity={}, points={}, balanceAfter={}",
                orderNo, patientId, itemId, quantity, totalPoints, balanceAfter);
        return new RewardDtos.ExchangeResp(orderNo, (int) totalPoints, balanceAfter);
    }

    /** 我的兑换订单（按创建时间倒序）。 */
    public PageResult<RewardDtos.OrderVO> orders(Long patientId, long page, long size) {
        Page<ExchangeOrder> result = exchangeOrderMapper.selectPage(newPage(page, size),
                new LambdaQueryWrapper<ExchangeOrder>()
                        .eq(ExchangeOrder::getPatientId, patientId)
                        .orderByDesc(ExchangeOrder::getCreatedAt)
                        .orderByDesc(ExchangeOrder::getId));
        return PageResult.of(result, MallService::toOrderVO);
    }

    // ==================================================================
    // 运营端：订单
    // ==================================================================

    /** 运营端订单列表：全量，可按状态筛选。 */
    public PageResult<RewardDtos.OrderVO> adminOrders(String status, long page, long size) {
        LambdaQueryWrapper<ExchangeOrder> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(status)) {
            wrapper.eq(ExchangeOrder::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        wrapper.orderByDesc(ExchangeOrder::getCreatedAt).orderByDesc(ExchangeOrder::getId);
        Page<ExchangeOrder> result = exchangeOrderMapper.selectPage(newPage(page, size), wrapper);
        return PageResult.of(result, MallService::toOrderVO);
    }

    /**
     * 订单状态流转：CREATED -> SHIPPED -> COMPLETED / CANCELLED。
     *
     * <p>状态推进用 CAS（{@code WHERE status = 原状态}）而不是「先查再改」：
     * 两个运营同时点「取消」时，只有一个能更新成功，库存与积分不会被回滚两次。</p>
     *
     * <p>取消会做两件事：回滚库存 + 退还积分。退还积分以
     * {@code refund:{orderNo}} 为幂等键，即使极端情况下重复触发也不会多退。</p>
     */
    @Transactional
    public RewardDtos.OrderVO updateOrderStatus(Long orderId, String targetStatus) {
        ExchangeOrder order = exchangeOrderMapper.selectById(orderId);
        if (order == null) {
            throw BizException.notFound("订单");
        }
        String from = order.getStatus() == null ? "" : order.getStatus();
        String to = targetStatus.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_TRANSITIONS.getOrDefault(from, Set.of()).contains(to)) {
            throw new BizException(ErrorCode.CONFLICT,
                    "订单状态不允许从 " + from + " 变更为 " + to);
        }

        // CAS：只有状态仍是读到的旧值时才更新，天然防止并发重复流转
        int affected = exchangeOrderMapper.update(null, new LambdaUpdateWrapper<ExchangeOrder>()
                .eq(ExchangeOrder::getId, orderId)
                .eq(ExchangeOrder::getStatus, from)
                .set(ExchangeOrder::getStatus, to)
                .set(ExchangeOrder::getUpdatedAt, LocalDateTime.now()));
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "订单状态已变化，请刷新后重试");
        }

        if (ORDER_CANCELLED.equals(to)) {
            // 商品行先回滚库存，再退积分：加锁顺序与外层兑换保持一致（商品 -> 患者）
            int quantity = order.getQuantity() == null ? 1 : order.getQuantity();
            mallItemMapper.restoreStock(order.getItemId(), quantity);
            pointsService.award(order.getPatientId(), PointsService.EVENT_EXCHANGE_REFUND,
                    "refund:" + order.getOrderNo(), order.getPointsCost(), "订单取消退还积分");
        }

        auditLogService.record("MALL_ORDER_STATUS", "exchange_order:" + orderId,
                from + " -> " + to + ", orderNo=" + order.getOrderNo());
        log.info("订单状态流转 orderNo={}, {} -> {}", order.getOrderNo(), from, to);

        ExchangeOrder latest = exchangeOrderMapper.selectById(orderId);
        return toOrderVO(latest == null ? order : latest);
    }

    // ==================================================================
    // 运营端：商品
    // ==================================================================

    /** 运营端商品列表：默认全量（含下架），可按 status 过滤。 */
    public List<RewardDtos.MallItemVO> adminListItems(Integer status) {
        LambdaQueryWrapper<MallItem> wrapper = new LambdaQueryWrapper<>();
        if (status != null) {
            wrapper.eq(MallItem::getStatus, status);
        }
        wrapper.orderByDesc(MallItem::getId);
        return mallItemMapper.selectList(wrapper).stream().map(MallService::toItemVO).toList();
    }

    /** 新增商品。 */
    @Transactional
    public RewardDtos.MallItemVO createItem(RewardDtos.MallItemUpsertReq req) {
        MallItem item = new MallItem();
        item.setName(req.name().trim());
        item.setDescription(req.description());
        item.setImage(req.image());
        item.setPointsCost(req.pointsCost());
        item.setStock(req.stock());
        item.setExchanged(0);
        item.setCategory(req.category());
        item.setStatus(req.status() == null ? 1 : req.status());
        mallItemMapper.insert(item);

        auditLogService.record("MALL_ITEM_CREATE", "mall_item:" + item.getId(),
                "name=" + item.getName() + ", pointsCost=" + item.getPointsCost() + ", stock=" + item.getStock());
        return toItemVO(item);
    }

    /**
     * 编辑商品。
     *
     * <p>用显式 set 而不是 {@code updateById}：PUT 语义是「整体覆盖」，
     * 需要允许把描述、图片等可选字段清空；{@code updateById} 会忽略 null 字段，改不成空。</p>
     *
     * <p>注意库存是「绝对值覆盖」：运营改库存与用户兑换并发时以运营填写的为准。
     * 若将来需要严格的增量调库，应另开一个 {@code stock = stock + delta} 的接口。</p>
     */
    @Transactional
    public RewardDtos.MallItemVO updateItem(Long itemId, RewardDtos.MallItemUpsertReq req) {
        MallItem existing = mallItemMapper.selectById(itemId);
        if (existing == null) {
            throw BizException.notFound("商品");
        }
        Integer status = req.status() == null ? existing.getStatus() : req.status();
        mallItemMapper.update(null, new LambdaUpdateWrapper<MallItem>()
                .eq(MallItem::getId, itemId)
                .set(MallItem::getName, req.name().trim())
                .set(MallItem::getDescription, req.description())
                .set(MallItem::getImage, req.image())
                .set(MallItem::getPointsCost, req.pointsCost())
                .set(MallItem::getStock, req.stock())
                .set(MallItem::getCategory, req.category())
                .set(MallItem::getStatus, status)
                .set(MallItem::getUpdatedAt, LocalDateTime.now()));

        auditLogService.record("MALL_ITEM_UPDATE", "mall_item:" + itemId,
                "name=" + req.name() + ", pointsCost=" + req.pointsCost() + ", stock=" + req.stock()
                        + ", status=" + status);
        MallItem latest = mallItemMapper.selectById(itemId);
        if (latest == null) {
            // 极端并发：编辑期间被其他运营删除
            throw BizException.notFound("商品");
        }
        return toItemVO(latest);
    }

    /** 逻辑删除商品；历史订单保留商品名/积分快照，不受影响。 */
    @Transactional
    public void deleteItem(Long itemId) {
        MallItem existing = mallItemMapper.selectById(itemId);
        if (existing == null) {
            throw BizException.notFound("商品");
        }
        mallItemMapper.deleteById(itemId);
        auditLogService.record("MALL_ITEM_DELETE", "mall_item:" + itemId, "name=" + existing.getName());
        log.info("运营下架并删除商品 itemId={}, name={}", itemId, existing.getName());
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    /**
     * 订单号：{@code EX + yyyyMMddHHmmss + 4 位随机数}，长度 20，符合 VARCHAR(32)。
     *
     * <p>演示场景够用；生产建议换成「日期 + 分库分表位 + 序列/雪花」，
     * 因为 4 位随机在同一秒内理论上有万分之一的碰撞概率（表中未建唯一索引）。</p>
     */
    private static String generateOrderNo() {
        return "EX" + LocalDateTime.now().format(ORDER_NO_TIME)
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10_000));
    }

    private static RewardDtos.MallItemVO toItemVO(MallItem item) {
        int stock = item.getStock() == null ? 0 : item.getStock();
        return new RewardDtos.MallItemVO(
                item.getId(),
                item.getName(),
                item.getDescription(),
                item.getImage(),
                item.getPointsCost(),
                stock,
                item.getExchanged() == null ? 0 : item.getExchanged(),
                item.getCategory(),
                item.getStatus(),
                stock <= 0);
    }

    private static RewardDtos.OrderVO toOrderVO(ExchangeOrder order) {
        return new RewardDtos.OrderVO(
                order.getId(),
                order.getOrderNo(),
                order.getPatientId(),
                order.getItemId(),
                order.getItemName(),
                order.getPointsCost(),
                order.getQuantity(),
                order.getStatus(),
                order.getReceiver(),
                order.getPhone(),
                order.getAddress(),
                order.getCreatedAt());
    }

    private static <T> Page<T> newPage(long page, long size) {
        long safePage = page < 1 ? 1 : page;
        long safeSize = size < 1 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        return new Page<>(safePage, safeSize);
    }
}
