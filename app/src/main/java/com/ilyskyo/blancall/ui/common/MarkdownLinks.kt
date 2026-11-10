// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.common

/** 文本中的一段：url 非空表示这段是可点击链接 */
internal data class TextRun(val text: String, val url: String? = null)

/**
 * Markdown 显式链接的目标白名单。
 *
 * 只放行 http/https/mailto：模型输出可能带 `file://`、`javascript:`、`intent://`
 * 等任意 scheme，`LinkAnnotation.Url` 最终走 `startActivity(ACTION_VIEW)`，
 * 没有匹配处理器时会从 pointer input 协程抛到主线程。相对路径同样降级为纯文本。
 */
internal fun safeMarkdownLink(destination: String?): String? {
    val value = destination?.trim().orEmpty()
    if (value.isEmpty()) return null
    val lower = value.lowercase(java.util.Locale.ROOT)
    return when {
        lower.startsWith("http://") || lower.startsWith("https://") ||
            lower.startsWith("mailto:") -> value
        else -> null
    }
}

// 中文句读也视为 URL 的终止符：否则「来源：https://a.com。下一句」会把整句吞进链接
private val URL_PATTERN = Regex("""https?://[^\s<>"'，。；：！？、）】》]+""", RegexOption.IGNORE_CASE)

/**
 * 按 http(s) URL 切段，供 Markdown 渲染器给裸地址加链接注解。
 *
 * 句末标点留在链接外；右括号只有在 URL 内没有对应左括号时才算句读符号。
 * 例：「见 https://a.com/x。下一句」→ 文本 / 链接 / 「。下一句」三段。
 */
internal fun splitPlainTextRuns(text: String): List<TextRun> {
    if (text.isEmpty()) return emptyList()
    val runs = mutableListOf<TextRun>()
    var cursor = 0
    for (match in URL_PATTERN.findAll(text)) {
        val raw = match.value
        val url = trimUrlTrailingPunctuation(raw)
        if (match.range.first > cursor) runs += TextRun(text.substring(cursor, match.range.first))
        runs += TextRun(url, url)
        val trailing = raw.substring(url.length)
        if (trailing.isNotEmpty()) runs += TextRun(trailing)
        cursor = match.range.last + 1
    }
    if (cursor < text.length) runs += TextRun(text.substring(cursor))
    // 把相邻纯文本合并，避免 UI 层为一句标点做多次 append
    val merged = mutableListOf<TextRun>()
    for (run in runs) {
        val prev = merged.lastOrNull()
        if (run.url == null && prev != null && prev.url == null) {
            merged[merged.lastIndex] = TextRun(prev.text + run.text)
        } else {
            merged += run
        }
    }
    return merged
}

private fun trimUrlTrailingPunctuation(raw: String): String {
    var end = raw.length
    while (end > 0) {
        val c = raw[end - 1]
        if (c in ".,;:!?，。；：！？") {
            end--
            continue
        }
        val opener = when (c) {
            ')' -> '('
            ']' -> '['
            '}' -> '{'
            '）' -> '（'
            '】' -> '【'
            '》' -> '《'
            else -> null
        }
        if (opener != null) {
            val slice = raw.substring(0, end)
            if (slice.count { it == c } > slice.count { it == opener }) {
                end--
                continue
            }
        }
        break
    }
    return raw.substring(0, end)
}
