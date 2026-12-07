package com.glucopilot.reward.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.reward.entity.MallItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface MallItemMapper extends BaseMapper<MallItem> {

    /**
     * 乐观扣减库存：库存不足时返回 0，由调用方回滚事务。
     * 用一条 SQL 完成「校验 + 扣减」，避免先查后改的并发超卖。
     */
    @Update("""
            UPDATE mall_item
               SET stock = stock - #{quantity},
                   exchanged = exchanged + #{quantity}
             WHERE id = #{id} AND stock >= #{quantity} AND status = 1 AND deleted = 0
            """)
    int deductStock(@Param("id") Long id, @Param("quantity") int quantity);

    /**
     * 取消订单时回滚库存。
     *
     * <p>{@code exchanged} 用 CASE 兜底归零而不是直接相减：历史数据/人工调库可能让
     * {@code exchanged < quantity}，直接减会出现负数，导致「已兑换数」统计失真。
     * 同样用一条 SQL 完成，避免「先查再改」在并发取消时把库存加回两次
     * （重复取消在 MallService 里由「状态 CAS」挡住）。</p>
     */
    @Update("""
            UPDATE mall_item
               SET stock = stock + #{quantity},
                   exchanged = CASE WHEN exchanged >= #{quantity} THEN exchanged - #{quantity} ELSE 0 END
             WHERE id = #{id} AND deleted = 0
            """)
    int restoreStock(@Param("id") Long id, @Param("quantity") int quantity);
}
