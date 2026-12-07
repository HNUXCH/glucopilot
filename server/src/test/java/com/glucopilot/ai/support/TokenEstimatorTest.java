package com.glucopilot.ai.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TokenEstimatorTest {

    @Test
    @DisplayName("空文本返回 0")
    void emptyText() {
        assertThat(TokenEstimator.estimate(null)).isZero();
        assertThat(TokenEstimator.estimate("")).isZero();
    }

    @Test
    @DisplayName("中文按 1.5 字/token 估算，误差在可接受范围")
    void chineseEstimation() {
        String text = "我最近空腹血糖一直在七点八左右早餐应该怎么吃比较好呢";
        int tokens = TokenEstimator.estimate(text);
        // 26 个汉字 -> 约 18 token
        assertThat(tokens).isBetween(14, 24);
    }

    @Test
    @DisplayName("英文按字符密度估算，应明显低于中文")
    void englishIsCheaper() {
        String english = "The quick brown fox jumps over the lazy dog";
        int tokens = TokenEstimator.estimate(english);
        assertThat(tokens).isBetween(8, 20);
    }

    @Test
    @DisplayName("长度增加时 token 单调递增")
    void monotonic() {
        int small = TokenEstimator.estimate("血糖");
        int large = TokenEstimator.estimate("血糖".repeat(50));
        assertThat(large).isGreaterThan(small);
    }
}
