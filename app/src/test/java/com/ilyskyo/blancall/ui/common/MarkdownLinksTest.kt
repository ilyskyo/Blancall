// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownLinksTest {

    @Test
    fun `裸链接与中文句读分段`() {
        val runs = splitPlainTextRuns("见 https://a.com/x。下一句")
        assertEquals(
            listOf(
                TextRun("见 "),
                TextRun("https://a.com/x", "https://a.com/x"),
                TextRun("。下一句")
            ),
            runs
        )
    }

    @Test
    fun `句末英文标点留在链接外`() {
        val runs = splitPlainTextRuns("Source: https://a.com/x, then stop.")
        assertEquals(listOf("Source: ", "https://a.com/x", ", then stop."), runs.map { it.text })
        assertEquals("https://a.com/x", runs.first { it.url != null }.url)
    }

    @Test
    fun `括号配对时右括号保留在链接内`() {
        val url = "https://en.wikipedia.org/wiki/Foo_(bar)"
        val runs = splitPlainTextRuns("($url)")
        assertEquals(url, runs.first { it.url != null }.url)
        assertEquals("(", runs.first().text)
        assertEquals(")", runs.last().text)
    }

    @Test
    fun `多个链接与纯文本`() {
        val runs = splitPlainTextRuns("A https://a.com 和 https://b.com/p?q=1 结束")
        assertEquals(5, runs.size)
        assertEquals(listOf("https://a.com", "https://b.com/p?q=1"), runs.mapNotNull { it.url })
    }

    @Test
    fun `没有链接时只有一个纯文本段`() {
        assertEquals(listOf(TextRun("没有任何链接")), splitPlainTextRuns("没有任何链接"))
        assertEquals(emptyList<TextRun>(), splitPlainTextRuns(""))
    }

    @Test
    fun `显式链接只放行 http https mailto`() {
        assertEquals("https://a.com", safeMarkdownLink("https://a.com"))
        assertEquals("http://a.com", safeMarkdownLink("http://a.com"))
        assertEquals("mailto:a@b.com", safeMarkdownLink("mailto:a@b.com"))
        assertEquals("HTTPS://A.COM", safeMarkdownLink("HTTPS://A.COM"))
        assertEquals(null, safeMarkdownLink("javascript:alert(1)"))
        assertEquals(null, safeMarkdownLink("file:///data/x"))
        assertEquals(null, safeMarkdownLink("intent://x"))
        assertEquals(null, safeMarkdownLink("/relative/path"))
        assertEquals(null, safeMarkdownLink(""))
        assertEquals(null, safeMarkdownLink(null))
    }
}
