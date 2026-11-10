// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.algorithm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiClozeGeneratorTest {

    @Test
    fun `重叠的字词区间只保留前面的一个`() {
        val sentences = listOf("abcdef")
        val result = AiClozeGenerator.buildWordResult(
            sentences,
            listOf(
                AiClozeGenerator.WordRange(0, 0, 2),
                AiClozeGenerator.WordRange(0, 1, 3),
                AiClozeGenerator.WordRange(0, 4, 5)
            )
        )
        // 中间那个与第一个重叠，必须丢弃；否则第二次 replace 会作用在已被改写的文本上
        assertEquals(2, result.blanks.size)
        assertEquals(setOf("ab", "e"), result.blanks.map { it.originalChar }.toSet())
        assertEquals(listOf("___cd___f"), result.sentences.map { it.text })
    }

    @Test
    fun `反向默写保持分句骨架_跨度按难度交给坐标`() {
        // 分句划分与每句一空必须和本地同形；跨度是难度旋钮，不在这里压平
        val clauses = listOf("王安石变法。", "然后得一夕安寝。")
        val result = AiClozeGenerator.buildDictationResult(
            clauses,
            listOf(
                AiClozeGenerator.WordRange(0, 0, 4),
                AiClozeGenerator.WordRange(1, 0, 5)
            )
        )
        val byOriginal = result.shuffledClauses.associateBy { it.originalIndex }
        assertEquals("___法。", byOriginal.getValue(0).displayText)
        assertEquals("___安寝。", byOriginal.getValue(1).displayText)
        // 分句原文一字不改；坐标非法的那一句回落本地 blankOneWordInClause（1-2 字）
        assertEquals(clauses, byOriginal.values.sortedBy { it.originalIndex }.map { it.originalText })
        val fallback = AiClozeGenerator.buildDictationResult(
            listOf("王安石变法。"), listOf(AiClozeGenerator.WordRange(0, 9, 12))
        )
        assertEquals(
            BlancallGenerator.blankOneWordInClause("王安石变法。"),
            fallback.shuffledClauses.single().displayText
        )
    }

    @Test
    fun `字词挖空的空不超过本地三字上限`() {
        // 本地候选窗口是 1..3 个连续汉字，AI 若给 5 字必须剪到 3 字，否则同一处两条路径挖法不同
        val sentences = listOf("王安石变法", "CO₂排放")
        val result = AiClozeGenerator.buildWordResult(
            sentences,
            listOf(
                AiClozeGenerator.WordRange(0, 0, 5),
                AiClozeGenerator.WordRange(1, 0, 5)
            )
        )
        assertEquals(listOf("王安石", "CO₂排放"), result.blanks.map { it.originalChar })
    }

    @Test
    fun `越界与零长度区间被丢弃`() {
        val sentences = listOf("abc")
        val result = AiClozeGenerator.buildWordResult(
            sentences,
            listOf(
                AiClozeGenerator.WordRange(0, -1, 2),
                AiClozeGenerator.WordRange(0, 2, 2),
                AiClozeGenerator.WordRange(1, 0, 1),
                AiClozeGenerator.WordRange(0, 1, 2)
            )
        )
        assertEquals(1, result.blanks.size)
        assertEquals("b", result.blanks.single().originalChar)
        assertEquals(listOf("a___c"), result.sentences.map { it.text })
    }

    @Test
    fun `薄弱优先请求带历史错句所在的分句编号_均衡不带`() {
        val sentences = listOf("甲一，甲二。", "乙。", "丙一，丙二。")
        val weak = AiClozeGenerator.buildSentenceRequest(
            "甲一，甲二。乙。丙一，丙二。", sentences, AiClozeGenerator.DIFFICULTY_EASY,
            customInput = "", strategy = "薄弱优先", weakSentenceIndices = setOf(2, 0)
        )
        // 句级错句编号要换成清单同一坐标系里的分句编号：句 0 → 0,1；句 2 → 3,4
        assertTrue(weak.contains("历史练习中错误率较高的分句编号：0,1,3,4"))
        assertTrue(weak.contains("优先在这些分句中挖空"))

        val balanced = AiClozeGenerator.buildSentenceRequest(
            "甲一，甲二。乙。丙一，丙二。", sentences, AiClozeGenerator.DIFFICULTY_EASY,
            customInput = "", strategy = "均衡", weakSentenceIndices = setOf(0, 2)
        )
        assertFalse(balanced.contains("历史练习中错误率较高的"))
    }

    @Test
    fun `句子挖空请求的清单粒度是分句`() {
        // 与本地 generateSentenceCloze 同一套切分：逗号/顿号/分号处断开
        val sentences = listOf("今日割五城，明日割十城。", "然后得一夕安寝。")
        val req = AiClozeGenerator.buildSentenceRequest(
            "", sentences, AiClozeGenerator.DIFFICULTY_EASY, customInput = ""
        )
        assertTrue(req.contains("[0] 今日割五城，"))
        assertTrue(req.contains("[1] 明日割十城。"))
        assertTrue(req.contains("[2] 然后得一夕安寝。"))
        assertEquals(3, AiClozeGenerator.sentenceClauseItems(sentences).size)
    }

    @Test
    fun `字词与反向默写也注入薄弱编号`() {
        val sentences = listOf("甲", "乙")
        val word = AiClozeGenerator.buildWordRequest(
            "甲乙", sentences, AiClozeGenerator.DIFFICULTY_HARD,
            customInput = "", strategy = "薄弱优先", weakSentenceIndices = setOf(1)
        )
        assertTrue(word.contains("历史练习中错误率较高的句子编号：1"))

        val dictation = AiClozeGenerator.buildDictationRequest(
            "甲乙", listOf("甲", "乙"), AiClozeGenerator.DIFFICULTY_HARD,
            customInput = "", strategy = "薄弱优先", weakClauseIndices = setOf(1)
        )
        assertTrue(dictation.contains("历史练习中错误率较高的分句编号：1"))
    }

    @Test
    fun `清单超限时只返回实际放得下的条数`() {
        // 每行约 5006 字符，两行 10012 放得下，第三行会超过 12000 上限
        val items = listOf("a".repeat(5000), "b".repeat(5000), "c".repeat(5000))
        assertEquals(2, AiClozeGenerator.coveredItemCount(items))
        assertEquals(2, AiClozeGenerator.coveredItemCount(listOf("短", "句")))
        assertEquals(0, AiClozeGenerator.coveredItemCount(emptyList()))
    }

    @Test
    fun `句子挖空结果只取合法分句编号`() {
        val sentences = listOf("甲。", "乙。", "丙。")
        val result = AiClozeGenerator.buildSentenceResult(sentences, setOf(0, 2, 9))
        assertEquals(2, result.blanks.size)
        assertEquals(listOf(0, 2), result.blanks.map { it.sentenceIndex })
    }

    @Test
    fun `AI挖空粒度是分句而不是整句`() {
        // 回归：整句挖会让 40 多字的句子只剩一个空，用户截图里「第一行没了」就是这个
        val sentences = listOf("今天下雨，我没出门，在家读书。")
        val result = AiClozeGenerator.buildSentenceResult(sentences, setOf(1))
        assertEquals(1, result.blanks.size)
        val blank = result.blanks.single()
        // 只挖第二个分句（去掉尾部逗号），前后文都留在正文里
        assertEquals("我没出门", blank.originalText)
        assertEquals(sentences.single().indexOf("我没出门"), blank.startInSentence)
        assertEquals("今天下雨，[1] ___，在家读书。", result.displayText)
    }

    @Test
    fun `同一句内相邻分句合并成复句空_与本地同形`() {
        val sentences = listOf("今日割五城，明日割十城。", "然后得一夕安寝。")
        val clauses = BlancallGenerator.clauseSpans(sentences)
        // 选中同一句内的两个相邻分句 + 第二句的一个分句
        val aiBlanks = AiClozeGenerator.buildSentenceResult(sentences, setOf(0, 1, 2)).blanks
        val localBlanks = BlancallGenerator.buildClauseBlanks(clauses, setOf(0, 1, 2))

        assertEquals("相邻分句合并 → 两个空", 2, aiBlanks.size)
        assertEquals("今日割五城，明日割十城", aiBlanks[0].originalText)
        assertEquals("然后得一夕安寝", aiBlanks[1].originalText)
        // AI 路径与本地路径必须逐字同形（含 sentenceIndex / 起止位置）
        assertEquals(localBlanks, aiBlanks)
    }

    @Test
    fun `AI句子挖空的展示文本必须带空位标记`() {
        // 回归：displayText 曾直接 join 原文，导出 PDF/分享图时没有空位、答案全露。
        val sentences = listOf("甲。", "乙。", "丙。")
        val result = AiClozeGenerator.buildSentenceResult(sentences, setOf(0, 2))
        assertTrue("AI 路径也必须带 [N] ___", result.displayText.contains("___"))
        assertEquals(
            result.blanks.size,
            Regex("""\[\d+] ___""").findAll(result.displayText).count()
        )
    }
}
