// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「重新生成某条回答」时的提问定位。
 *
 * 纯函数，覆盖的是截断边界：历史残缺（助手打头）、目标就是第一条、越界。
 * 这些情况一旦判错，重发出去的会是**别的**提问 —— 用户看到的回答与问题对不上。
 */
class AiTurnIndexTest {

    private val roles = listOf("assistant", "user", "assistant", "user", "assistant", "user", "assistant")

    @Test
    fun `定位最近的提问`() {
        assertEquals(1, precedingUserTurn(roles, 2))
        assertEquals(3, precedingUserTurn(roles, 4))
        assertEquals(5, precedingUserTurn(roles, 6))
    }

    @Test
    fun `助手气泡打头时没有可重发的提问`() {
        // 只截到第一条助手消息（欢迎语）之前：前面没有 user
        assertNull(precedingUserTurn(roles, 0))
        assertNull(precedingUserTurn(listOf("assistant", "assistant"), 1))
    }

    @Test
    fun `越界与末尾之外`() {
        assertNull(precedingUserTurn(roles, -1))
        assertNull(precedingUserTurn(roles, roles.size + 1))
        // 末尾之后 = 最后那条 assistant 对应的提问之前最近的那个 user
        assertEquals(5, precedingUserTurn(roles, roles.size))
    }
}
