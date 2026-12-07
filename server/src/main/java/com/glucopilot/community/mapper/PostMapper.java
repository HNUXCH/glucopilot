package com.glucopilot.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.community.entity.Post;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PostMapper extends BaseMapper<Post> {

    @Select("""
            SELECT topic, COUNT(*) AS cnt
            FROM post
            WHERE deleted = 0 AND status = 'PUBLISHED' AND topic IS NOT NULL
            GROUP BY topic
            ORDER BY cnt DESC
            """)
    List<Map<String, Object>> countByTopic();

    @Select("SELECT COUNT(*) FROM post WHERE deleted = 0 AND status = #{status}")
    long countByStatus(String status);

    /**
     * 浏览量原子 +1。
     *
     * <p>为什么必须用 SQL 自增：详情页是最高频的读接口，如果先在 Java 里
     * {@code viewCount + 1} 再整行 update，并发请求会互相覆盖（典型的丢失更新），
     * 浏览量会明显偏小。交给数据库做 {@code view_count = view_count + 1}，
     * 行锁保证每一次自增都不丢。</p>
     */
    @Update("UPDATE post SET view_count = view_count + 1 WHERE id = #{id} AND deleted = 0")
    int incrementViewCount(@Param("id") Long id);

    /**
     * 点赞数原子 +1。
     *
     * <p>点赞是典型的「读-判断-写」场景，多个用户同时点赞时内存计数会互相覆盖；
     * 这里只做原子自增，由 {@code post_like} 的唯一索引保证「同一人只点一次」。</p>
     */
    @Update("UPDATE post SET like_count = like_count + 1 WHERE id = #{id} AND deleted = 0")
    int incrementLikeCount(@Param("id") Long id);

    /** 评论数原子 +1，理由同上：评论并发量高，绝不能先读后写。 */
    @Update("UPDATE post SET comment_count = comment_count + 1 WHERE id = #{id} AND deleted = 0")
    int incrementCommentCount(@Param("id") Long id);
}
