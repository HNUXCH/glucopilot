package com.glucopilot.reward.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.reward.dto.RewardDtos;
import com.glucopilot.reward.entity.PointsRecord;
import com.glucopilot.reward.mapper.PointsRecordMapper;
import com.glucopilot.reward.mapper.PointsWalletMapper;
import java.time.LocalDateTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 积分账本服务。
 *
 * <h3>三条硬规则</h3>
 * <ol>
 *   <li><b>幂等</b>：每一次加减分都必须带业务单号 {@code bizId}，
 *       同一 (patientId, eventType, bizId) 只记账一次。前端重试、MQ 重投、
 *       运营重复点「通过」都不会把积分刷爆。</li>
 *   <li><b>不丢更新</b>：余额变更只有一条 {@code UPDATE patient SET points_balance = points_balance + delta}，
 *       先在 Java 里算好绝对值再 update 会在并发下互相覆盖。</li>
 *   <li><b>可对账</b>：余额与流水在同一事务内写入，流水记录 {@code balance_after}，
 *       任何时刻都能用「期初 + 流水 = 期末」校验账目。</li>
 * </ol>
 *
 * <h3>并发控制</h3>
 * 事务开始时先 {@code SELECT ... FOR UPDATE} 锁住患者行，把「幂等判重 + 余额变更 + 写流水」
 * 串成同一临界区。锁按 patientId 分散，不同患者之间互不阻塞；
 * 锁顺序统一为「商品行 → 患者行」（见 {@code MallService}），避免死锁。
 */
@Slf4j
@Service
public class PointsService {

    // ---------------- 积分规则（产品口径，集中在这里避免散落） ----------------

    /** 记录一次血糖 +5。 */
    public static final int POINTS_RECORD_GLUCOSE = 5;
    /** 每日首次打卡 +10。 */
    public static final int POINTS_DAILY_CHECKIN = 10;
    /** 发帖通过审核 +20；被审核拒绝不发放。 */
    public static final int POINTS_POST_CREATED = 20;

    public static final String EVENT_RECORD_GLUCOSE = "RECORD_GLUCOSE";
    public static final String EVENT_DAILY_CHECKIN = "DAILY_CHECKIN";
    public static final String EVENT_POST_CREATED = "POST_CREATED";
    public static final String EVENT_EXCHANGE = "EXCHANGE";
    public static final String EVENT_EXCHANGE_REFUND = "EXCHANGE_REFUND";
    public static final String EVENT_ADMIN_ADJUST = "ADMIN_ADJUST";

    /** 缓存名。余额读多写少，用 Caffeine 挡一层；TTL 由 spring.cache.caffeine.spec 控制。 */
    private static final String CACHE_NAME = "pointsBalance";

    private static final long DEFAULT_PAGE_SIZE = 10L;
    private static final long MAX_PAGE_SIZE = 100L;

    private final PointsRecordMapper pointsRecordMapper;
    private final PointsWalletMapper pointsWalletMapper;

    public PointsService(PointsRecordMapper pointsRecordMapper, PointsWalletMapper pointsWalletMapper) {
        this.pointsRecordMapper = pointsRecordMapper;
        this.pointsWalletMapper = pointsWalletMapper;
    }

    // ==================================================================
    // 余额
    // ==================================================================

    /**
     * 查询积分余额。
     *
     * <p>走本地缓存：积分余额在「我的」页面几乎每次进入都会读，
     * 而变更只发生在记录血糖/打卡/兑换等低频动作上，缓存收益明显。</p>
     */
    @Cacheable(cacheNames = CACHE_NAME, key = "#patientId")
    public int balance(Long patientId) {
        Integer balance = pointsWalletMapper.selectBalance(patientId);
        if (balance == null) {
            throw BizException.notFound("患者");
        }
        return balance;
    }

    /**
     * 积分流水分页。
     *
     * <p>按时间倒序；同一秒内写多条时用 id 兜底排序，保证分页稳定（不会重复/漏记录）。</p>
     */
    public PageResult<RewardDtos.PointsRecordVO> records(Long patientId, long page, long size) {
        Page<PointsRecord> result = pointsRecordMapper.selectPage(newPage(page, size),
                new LambdaQueryWrapper<PointsRecord>()
                        .eq(PointsRecord::getPatientId, patientId)
                        .orderByDesc(PointsRecord::getCreatedAt)
                        .orderByDesc(PointsRecord::getId));
        return PageResult.of(result, PointsService::toRecordVO);
    }

    // ==================================================================
    // 奖励 / 扣减
    // ==================================================================

    /**
     * 发放积分（幂等）。
     *
     * @param patientId 患者 ID
     * @param eventType 事件类型，见本类常量
     * @param bizId     幂等键（业务单号），如 {@code post:10}、{@code glucose:88}
     * @param amount    奖励分值，必须为正数
     * @param remark    流水备注（给用户看的文案）
     * @return 记账后的余额
     */
    @Transactional
    @CacheEvict(cacheNames = CACHE_NAME, key = "#patientId")
    public int award(Long patientId, String eventType, String bizId, int amount, String remark) {
        if (amount <= 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "奖励积分必须为正数");
        }
        return change(patientId, eventType, bizId, amount, remark);
    }

    /**
     * 扣减积分（幂等）。
     *
     * <p>余额不足时抛 {@link ErrorCode#POINTS_NOT_ENOUGH}，由调用方的事务回滚
     * （例如商城兑换会连带回滚已扣的库存）。</p>
     *
     * @return 扣减后的余额
     */
    @Transactional
    @CacheEvict(cacheNames = CACHE_NAME, key = "#patientId")
    public int deduct(Long patientId, int amount, String eventType, String bizId, String remark) {
        if (amount <= 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "扣减积分必须为正数");
        }
        return change(patientId, eventType, bizId, -amount, remark);
    }

    /**
     * 积分变更的唯一实现：加锁 -> 幂等判重 -> 原子变更 -> 回读余额 -> 写流水。
     *
     * @param delta 正数增加，负数扣减
     */
    private int change(Long patientId, String eventType, String bizId, int delta, String remark) {
        // 1) 行锁：同一患者的积分变更串行化，避免两个并发请求同时通过下面的幂等判重
        Long locked = pointsWalletMapper.lockByPatientId(patientId);
        if (locked == null) {
            throw BizException.notFound("患者");
        }

        // 2) 幂等：同一业务单号只记一次账（重复请求直接返回当前余额）
        if (StringUtils.hasText(bizId)
                && pointsRecordMapper.countByBiz(patientId, eventType, bizId) > 0) {
            Integer current = pointsWalletMapper.selectBalance(patientId);
            log.info("积分幂等命中，跳过记账 patientId={}, eventType={}, bizId={}", patientId, eventType, bizId);
            return current == null ? 0 : current;
        }

        // 3) 原子变更：余额不足时 WHERE 不成立，返回 0 行
        int affected = pointsWalletMapper.addPoints(patientId, delta);
        if (affected == 0) {
            throw new BizException(ErrorCode.POINTS_NOT_ENOUGH);
        }

        // 4) 回读余额写流水：与变更同事务，balance_after 一定等于变更后的真实值
        Integer balanceAfter = pointsWalletMapper.selectBalance(patientId);
        int safeBalance = balanceAfter == null ? 0 : balanceAfter;

        PointsRecord record = new PointsRecord();
        record.setPatientId(patientId);
        record.setChangeAmount(delta);
        record.setBalanceAfter(safeBalance);
        record.setEventType(eventType);
        record.setBizId(bizId);
        record.setRemark(remark);
        record.setCreatedAt(LocalDateTime.now());
        pointsRecordMapper.insert(record);

        log.info("积分变更 patientId={}, eventType={}, bizId={}, delta={}, balanceAfter={}",
                patientId, eventType, bizId, delta, safeBalance);
        return safeBalance;
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    private static RewardDtos.PointsRecordVO toRecordVO(PointsRecord record) {
        return new RewardDtos.PointsRecordVO(
                record.getId(),
                record.getChangeAmount(),
                record.getBalanceAfter(),
                record.getEventType(),
                record.getRemark(),
                record.getCreatedAt());
    }

    private static <T> Page<T> newPage(long page, long size) {
        long safePage = page < 1 ? 1 : page;
        long safeSize = size < 1 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        return new Page<>(safePage, safeSize);
    }
}
