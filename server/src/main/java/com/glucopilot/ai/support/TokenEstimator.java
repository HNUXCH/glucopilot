package com.glucopilot.ai.support;

/**
 * 轻量 Token 估算器。
 *
 * <p>不引入 tiktoken 之类的重依赖：中文场景下 1 token ≈ 1.5 个汉字，
 * 英文/数字约 4 字符 1 token。用于上下文预算控制，误差 10% 以内完全够用。</p>
 */
public final class TokenEstimator {

    private TokenEstimator() {
    }

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN) {
                cjk++;
            } else {
                other++;
            }
        }
        return (int) Math.ceil(cjk / 1.5) + (int) Math.ceil(other / 4.0) + 4;
    }

    public static int estimateMessages(Iterable<String> texts) {
        int total = 0;
        for (String t : texts) {
            total += estimate(t);
        }
        return total;
    }
}
