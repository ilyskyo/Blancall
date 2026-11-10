// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「测试连接」的应答判定。
 *
 * 背景（真实故障）：旧实现把非流式应答的 `message.content` 非空当唯一成功条件，
 * 并给探测请求设了 max_tokens=8。思考型模型（DeepSeek 系新模型、各类 reasoning 变体）
 * 会把这 8 个 token 全花在 reasoning 上，正文是空串 —— 于是一个明明能正常对话的配置
 * 被报成「AI 未返回有效内容」。下面第一条用例就是那个报文形状。
 */
class AiClientProbeTest {

    @Test
    fun `正文为空但带了思考内容也算连通`() {
        val body = """
            {"choices":[{"index":0,"message":{"role":"assistant","content":"","reasoning_content":"用户在打招呼"},
            "finish_reason":"length"}],"usage":{"total_tokens":8}}
        """.trimIndent()
        val verdict = AiClient.probeVerdict(body)
        assertTrue("思考型模型被误判为失败", verdict is ProbeVerdict.Ok)
        verdict as ProbeVerdict.Ok
        assertTrue("reasoning_content 应算作有内容", verdict.hasText)
        assertEquals("length", verdict.finishReason)
    }

    @Test
    fun `正文为空且没有思考内容也仍然是连通的`() {
        val body = """{"choices":[{"message":{"role":"assistant","content":""},"finish_reason":"length"}]}"""
        val verdict = AiClient.probeVerdict(body)
        assertTrue(verdict is ProbeVerdict.Ok)
        assertFalse("没有正文时 hasText 应为 false", (verdict as ProbeVerdict.Ok).hasText)
    }

    @Test
    fun `正文字段缺失时不会被当成字符串 null`() {
        // optString 在字段缺失时返回 "null" 字面量：老代码就栽在这上面
        val body = """{"choices":[{"message":{"role":"assistant"},"finish_reason":"stop"}]}"""
        val verdict = AiClient.probeVerdict(body)
        assertTrue(verdict is ProbeVerdict.Ok)
        verdict as ProbeVerdict.Ok
        assertFalse(verdict.hasText)
        assertEquals("stop", verdict.finishReason)
    }

    @Test
    fun `正常应答算连通`() {
        val body = """{"choices":[{"message":{"role":"assistant","content":"OK"}}]}"""
        val verdict = AiClient.probeVerdict(body)
        assertEquals(ProbeVerdict.Ok(hasText = true, finishReason = null), verdict)
    }

    @Test
    fun `二零零里带 error 对象要报服务端原因`() {
        val body = """{"error":{"message":"Insufficient balance","type":"insufficient_quota"}}"""
        val verdict = AiClient.probeVerdict(body)
        assertTrue(verdict is ProbeVerdict.ServerError)
        assertTrue((verdict as ProbeVerdict.ServerError).message.contains("Insufficient balance"))
    }

    @Test
    fun `没有 choices 说明请求没被真正受理`() {
        assertEquals(ProbeVerdict.NoChoices, AiClient.probeVerdict("""{"id":"x","usage":{"total_tokens":0}}"""))
        assertEquals(ProbeVerdict.NoChoices, AiClient.probeVerdict("""{"choices":[]}"""))
    }

    @Test
    fun `打到了网页或代理提示页要算无效应答`() {
        assertEquals(ProbeVerdict.Unparsable, AiClient.probeVerdict("<html><body>502 Bad Gateway</body></html>"))
        assertEquals(ProbeVerdict.EmptyBody, AiClient.probeVerdict("   "))
    }
}
