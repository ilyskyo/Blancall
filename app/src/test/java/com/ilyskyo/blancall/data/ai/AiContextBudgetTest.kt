// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiContextBudgetTest {

    private fun profile(model: String, contextTokens: Int = 0) = AiChatProfile(
        id = "id",
        name = "name",
        baseUrl = "https://example.com/v1",
        apiKeyEnc = "enc",
        model = model,
        contextTokens = contextTokens
    )

    @Test
    fun `先识别显式窗口标记`() {
        assertEquals(32_000, AiContextBudget.inferTokens("some-32k-model"))
        assertEquals(128_000, AiContextBudget.inferTokens("vendor/model-128K"))
        assertEquals(1_000_000, AiContextBudget.inferTokens("model-1m"))
    }

    @Test
    fun `常见模型族按保守窗口推断`() {
        assertEquals(200_000, AiContextBudget.inferTokens("claude-3-5-sonnet"))
        assertEquals(1_000_000, AiContextBudget.inferTokens("gemini-1.5-pro"))
        assertEquals(128_000, AiContextBudget.inferTokens("gpt-4o-mini"))
        assertEquals(64_000, AiContextBudget.inferTokens("deepseek-chat"))
        assertEquals(128_000, AiContextBudget.inferTokens("glm-4-plus"))
        assertEquals(32_000, AiContextBudget.inferTokens("qwen2.5-72b"))
        assertEquals(8_192, AiContextBudget.inferTokens("unknown-model"))
    }

    @Test
    fun `显式配置优先于推断`() {
        assertEquals(32_768, AiContextBudget.effectiveTokens(profile("gpt-4o", 32_768)))
        assertEquals(128_000, AiContextBudget.effectiveTokens(profile("gpt-4o")))
    }

    @Test
    fun `字符预算有上下限且 system 与历史不重叠`() {
        assertEquals(16_384, AiContextBudget.charBudget(8_192))
        assertEquals(400_000, AiContextBudget.charBudget(1_000_000))
        assertEquals(8_192, AiContextBudget.charBudget(1_024))
        val chars = AiContextBudget.charBudget(8_192)
        val system = AiContextBudget.systemPromptChars(chars)
        val history = AiContextBudget.historyChars(chars)
        assertEquals(chars, system + history)
        assertTrue(system > 0 && history > 0)
    }
}
