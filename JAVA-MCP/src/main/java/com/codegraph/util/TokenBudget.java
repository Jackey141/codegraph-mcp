package com.codegraph.util;

import java.nio.charset.StandardCharsets;

/**
 * Token 预算估算（启发式，零依赖）：按紧凑 JSON 的 UTF-8 字节数 / 3 保守估计。
 *
 * <p>英文标识符约 3~4 字节/token，中文约 3 字节/字符（1 token/字），除以 3 是偏保守（高估）的口径，
 * 保证「估算不超预算」时实际 token 也不超。不是精确 tokenizer，只用于裁剪决策与预算披露。
 */
public final class TokenBudget {

    public static final int BYTES_PER_TOKEN = 3;

    private TokenBudget() {
    }

    public static int estimateTokens(Object value) {
        if (value == null) {
            return 0;
        }
        String json = Json.compact(value);
        return (int) Math.ceil(json.getBytes(StandardCharsets.UTF_8).length / (double) BYTES_PER_TOKEN);
    }

    public static int estimateTokensOfText(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return (int) Math.ceil(text.getBytes(StandardCharsets.UTF_8).length / (double) BYTES_PER_TOKEN);
    }
}
