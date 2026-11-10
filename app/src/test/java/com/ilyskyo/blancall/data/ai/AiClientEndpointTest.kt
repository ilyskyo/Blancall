// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiClientEndpointTest {

    @Test
    fun `根地址补全 chat completions`() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiClient.chatEndpoint("https://api.deepseek.com/v1/")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiClient.chatEndpoint("  https://api.openai.com/v1  ")
        )
    }

    @Test
    fun `完整端点不会重复拼接`() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiClient.chatEndpoint("https://api.openai.com/v1/chat/completions/")
        )
    }

    @Test
    fun `本机与模拟器地址识别`() {
        assertTrue(AiClient.isLocalEndpoint("http://localhost:11434/v1"))
        assertTrue(AiClient.isLocalEndpoint("http://127.0.0.1:8080"))
        assertTrue(AiClient.isLocalEndpoint("http://10.0.2.2:1234/v1"))
        assertTrue(AiClient.isLocalEndpoint("http://[::1]:8080"))
        assertFalse(AiClient.isLocalEndpoint("https://api.openai.com/v1"))
        assertFalse(AiClient.isLocalEndpoint("http://192.168.1.5:11434"))
        assertFalse(AiClient.isLocalEndpoint(""))
    }
}
