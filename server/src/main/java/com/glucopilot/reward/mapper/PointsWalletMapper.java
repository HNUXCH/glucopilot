package com.glucopilot.reward.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 积分钱包（{@code patient.points_balance}）的原子操作入口。
 *
 * <p><b>为什么不直接往 {@code PatientMapper} 里加方法</b>：{@code patient} 表归「患者档案」域所有，
 * 积分模块只通过这个专用 Mapper 做「行锁 + 原子加减」，既避免跨域修改他人的 Mapper，
 * 也把所有跟余额有关的 SQL 集中在一处，方便 DBA 审计与加索引。</p>
 *
 * <p><b>为什么不能先查再改</b>：{@code balance = balance + delta} 如果拆成
 * 「SELECT 余额 → Java 相加 → UPDATE 绝对值」，两个并发请求会读到同一个旧值，
 * 后写入的覆盖先写入的（丢失更新），用户会凭空多出或少掉积分。
 * 这里把「校验 + 变更」压进一条 UPDATE，由数据库行锁保证串行、结果准确。</p>
 */
@Mapper
public interface PointsWalletMapper {

    /**
     * 对患者行加排他锁（{@code SELECT ... FOR UPDATE}）。
     *
     * <p>用途是给「幂等判重 + 记账」这段临界区加锁：同一患者的积分变更被串行化后，
     * {@code points_record} 的 bizId 判重才不会在并发窗口里被击穿。
     * 必须在事务中调用，事务提交/回滚时锁自动释放。</p>
     *
     * @return 患者 ID；null 表示患者不存在或已注销
     */
    @Select("SELECT id FROM patient WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    Long lockByPatientId(@Param("id") Long id);

    /**
     * 原子加减积分：{@code points_balance >= 0} 作为约束写在 WHERE 里。
     *
     * @param delta 正数表示增加，负数表示扣减
     * @return 影响行数；0 表示余额不足（或患者不存在），调用方据此抛业务异常
     */
    @Update("""
            UPDATE patient
               SET points_balance = points_balance + #{delta}
             WHERE id = #{id} AND deleted = 0 AND points_balance + #{delta} >= 0
            """)
    int addPoints(@Param("id") Long id, @Param("delta") int delta);

    /** 回读余额，用于写流水里的 {@code balance_after}（与变更处于同一事务、同一快照）。 */
    @Select("SELECT points_balance FROM patient WHERE id = #{id} AND deleted = 0")
    Integer selectBalance(@Param("id") Long id);
}
