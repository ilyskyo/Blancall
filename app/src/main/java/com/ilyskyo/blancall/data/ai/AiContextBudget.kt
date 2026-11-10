// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.data.ai

/**
 * 上下文预算：把「模型窗口」换算成发送给 API 的字符预算。
 *
 * 字符数不等于 token 数，中英混排差异很大；这里用 1 token ≈ 2 字符的保守口径，
 * 宁可少发一点，也不要把 400 错误留给用户。用户可以在配置里手动覆盖推断值。
 */
object AiContextBudget {

    /** 配置里 contextTokens = 0 表示自动 */
    const val AUTO = 0

    const val MIN_TOKENS = 4_096
    const val MAX_TOKENS = 1_000_000

    /** 无法识别模型名时的保守默认值：8K 窗口，约等于旧版固定的 14k 字符预算 */
    const val DEFAULT_TOKENS = 8_192

    const val MIN_CHARS = 8_000
    const val MAX_CHARS = 400_000

    /** system 提示占 60%，其余留给多轮历史 */
    private const val SYSTEM_SHARE_NUM = 3
    private const val SYSTEM_SHARE_DEN = 5

    /** 常见模型族：没有显式 32k/128k 等标记时的兜底 */
    fun inferTokens(model: String): Int {
        val m = model.lowercase()
        val explicit = Regex("""(\d+)\s*([km])""").find(m)?.let { match ->
            val value = match.groupValues[1].toIntOrNull() ?: return@let null
            if (match.groupValues[2] == "m") value * 1_000_000 else value * 1_000
        }
        if (explicit != null) return explicit.coerceIn(MIN_TOKENS, MAX_TOKENS)

        return when {
            "claude" in m -> 200_000
            "gemini" in m -> 1_000_000
            "gpt-4o" in m || "gpt-4.1" in m || "gpt-4-turbo" in m -> 128_000
            "deepseek" in m -> 64_000
            "kimi" in m || "moonshot" in m -> 128_000
            "glm" in m -> 128_000
            "qwen" in m -> 32_000
            else -> DEFAULT_TOKENS
        }.coerceIn(MIN_TOKENS, MAX_TOKENS)
    }

    fun effectiveTokens(profile: AiChatProfile?): Int {
        val explicit = profile?.contextTokens ?: AUTO
        if (explicit > 0) return explicit.coerceIn(MIN_TOKENS, MAX_TOKENS)
        return inferTokens(profile?.model.orEmpty())
    }

    /** token 预算 → 字符预算（1 token ≈ 2 字符的保守折算） */
    fun charBudget(tokens: Int): Int =
        (tokens.coerceIn(MIN_TOKENS, MAX_TOKENS) * 2).coerceIn(MIN_CHARS, MAX_CHARS)

    fun systemPromptChars(charBudget: Int): Int =
        (charBudget * SYSTEM_SHARE_NUM / SYSTEM_SHARE_DEN).coerceAtLeast(4_000)

    fun historyChars(charBudget: Int): Int =
        (charBudget - systemPromptChars(charBudget)).coerceAtLeast(2_000)
}
