// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as MdText
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

// ═══════════════════════════════════════════
//  排版度量：这里的数字决定"读起来松不松"
// ═══════════════════════════════════════════

/** 小节之间：让下一节和上面的内容分开，但不至于断成两页 */
private val SPACE_SECTION = 18.dp
/** 子标题上方 */
private val SPACE_SUB = 13.dp
/** 正文段落之间 */
private val SPACE_BODY = 9.dp
/** 列表整体与上文之间 */
private val SPACE_LIST = 8.dp
/** 列表项与列表项之间：最紧，读成一串 */
private val SPACE_ITEM = 4.dp

/**
 * 项目符号列的宽度。符号在列内**右对齐**、正文从列右边缘起排 ——
 * 于是 "•" 和 "1." 的内容起点是同一条轴，换行也回到这条轴。
 * 早期版本把符号当普通文字塞进段落，续行直接顶到最左，与符号完全不成轴。
 */
private val LIST_GUTTER = 20.dp

/** 模型不守规矩时写的字面符号（Markdown 只认 "- " / "* " / "1. "） */
private val LITERAL_BULLET = Regex("""^[ \t]*([•·▪‣∙●○▫◦])[ \t]*""")
private val LITERAL_ORDERED = Regex("""^[ \t]*(\d{1,2})[.、)][ \t]+""")

/** 正文里的量化数字（12 个、0 次、61%）：只在训练分析这类"数据值得被看见"的场景高亮 */
private val STAT_TOKEN = Regex("""\d+(?:\.\d+)?\s*(?:%|个|次|分|字|空|处|倍|天|条|项|句)""")

/** commonmark 子节点列表（Node API 为 firstChild/next 链表） */
private fun Node.childrenOf(): List<Node> {
    val out = mutableListOf<Node>()
    var c = firstChild
    while (c != null) { out.add(c); c = c.next }
    return out
}

/**
 * Markdown 文本渲染（块级 + 行内样式）：供 AI 对话气泡 / 训练分析等 AI 生成文本使用。
 * 支持：标题、段落、粗体/斜体、行内代码、代码块、有序/无序列表、引用、分割线、换行。
 *
 * 排版规则（与"把 Markdown 原样倒出来"的区别）：
 * 1. 块间距按类型分级 —— 标题贴上它的正文、正文之间松、列表项之间最紧；
 * 2. 列表做真悬挂缩进，符号右对齐成一条轴；
 * 3. 模型写在段落里的字面 `•` 会被识别回列表（否则续行顶格，成篇最丑的一处）；
 * 4. 形如 `**整体表现：** 正文…` 的"行内标签 + 长句"拆成小节标签 + 正文两行；
 * 5. 可选：量化数字着色（[emphasizeStats]），让成绩类信息从文字流里浮出来。
 *
 * @param bodyStyle 正文（段落 / 列表 / 裸文本）的排版。默认 bodyMedium；
 *   AI 对话页的通栏回答会传一档更大的字号 —— 气泡内 14sp 合适，铺成一整段长文就偏小。
 * @param accentColor 小节标签与数字强调的取色；null 时跟随主题 primary。
 * @param emphasizeStats 是否把「12 个 / 0 次 / 61%」这类量化词着色加粗。
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    bodyStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    accentColor: Color? = null,
    emphasizeStats: Boolean = false
) {
    val doc = remember(markdown) { Parser.builder().build().parse(markdown) }
    val linkColor = MaterialTheme.colorScheme.primary
    val accent = accentColor ?: MaterialTheme.colorScheme.primary
    RenderBlocks(
        nodes = doc.childrenOf(),
        contentColor = contentColor,
        linkColor = linkColor,
        accent = accent,
        bodyStyle = bodyStyle,
        emphasizeStats = emphasizeStats
    )
}

/** 按节点类型给块间距：标题给最大的上方留白，列表项给最小的 */
private fun spacingFor(node: Node): androidx.compose.ui.unit.Dp = when (node) {
    is Heading -> if (node.level <= 2) SPACE_SECTION else SPACE_SUB
    is BulletList, is OrderedList -> SPACE_LIST
    is BlockQuote -> SPACE_LIST
    is ThematicBreak -> SPACE_SECTION
    is FencedCodeBlock, is IndentedCodeBlock -> SPACE_LIST
    else -> SPACE_BODY
}

/** 逐块渲染，块间距由[spacingFor]决定（首个块不留白） */
@Composable
private fun RenderBlocks(
    nodes: List<Node>,
    contentColor: Color,
    linkColor: Color,
    accent: Color,
    bodyStyle: TextStyle,
    emphasizeStats: Boolean
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        nodes.forEachIndexed { index, node ->
            Box(modifier = Modifier.padding(top = if (index == 0) 0.dp else spacingFor(node))) {
                RenderBlock(node, contentColor, linkColor, accent, bodyStyle, emphasizeStats)
            }
        }
    }
}

@Composable
private fun RenderBlock(
    node: Node,
    contentColor: Color,
    linkColor: Color,
    accent: Color,
    bodyStyle: TextStyle,
    emphasizeStats: Boolean
) {
    when (node) {
        is Heading -> {
            // 标题字号跟随正文字号缩放：对话气泡里正文 14sp、分析页正文 16sp，
            // 如果标题写死 16sp，分析页的 h3 会比正文还小。
            val raw = bodyStyle.fontSize
            val base = if (raw == TextUnit.Unspecified) 14f else raw.value
            val top = node.level <= 2
            val size = base * if (top) 1.18f else 1.05f
            Text(
                text = inlineAnnotated(node, linkColor, emphasizeStats, accent),
                fontSize = size.sp,
                lineHeight = (size * 1.42f).sp,
                fontWeight = FontWeight.SemiBold,
                color = contentColor
            )
        }

        is Paragraph -> {
            // 「**小节：** 后面跟一段」是最常见的模型写法。不拆的话标签和长句挤在同一行、
            // 同一字重，「整体表现 / 错误类型解读 / 建议」三个小节会连成一坨。
            val labeled = splitLeadingLabel(node, linkColor, emphasizeStats, accent)
            val literal = if (labeled == null) matchLiteralMarker(inlineAnnotated(node, linkColor, emphasizeStats, accent)) else null
            when {
                labeled != null -> Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = labeled.first,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.6.sp,
                        color = accent.copy(alpha = 0.85f),
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                    labeled.second?.let {
                        Text(text = it, style = bodyStyle, color = contentColor)
                    }
                }
                literal != null -> ListRow(
                    marker = literal.first,
                    markerColor = contentColor.copy(alpha = 0.55f),
                    body = listOf(LiteralBlock(literal.second)),
                    contentColor = contentColor,
                    linkColor = linkColor,
                    accent = accent,
                    bodyStyle = bodyStyle,
                    emphasizeStats = emphasizeStats
                )
                else -> Text(text = inlineAnnotated(node, linkColor, emphasizeStats, accent), style = bodyStyle, color = contentColor)
            }
        }

        is BulletList -> Column(Modifier.fillMaxWidth()) {
            node.childrenOf().forEachIndexed { i, item ->
                Box(modifier = Modifier.padding(top = if (i == 0) 0.dp else SPACE_ITEM)) {
                    RenderListItem(item, "•", contentColor, linkColor, accent, bodyStyle, emphasizeStats)
                }
            }
        }

        is OrderedList -> Column(Modifier.fillMaxWidth()) {
            var idx = node.startNumber
            node.childrenOf().forEachIndexed { i, item ->
                Box(modifier = Modifier.padding(top = if (i == 0) 0.dp else SPACE_ITEM)) {
                    RenderListItem(item, "$idx.", contentColor, linkColor, accent, bodyStyle, emphasizeStats)
                }
                idx++
            }
        }

        is BlockQuote -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SmoothRoundedCornerShape(8.dp))
                .background(contentColor.copy(alpha = 0.05f))
                .drawBehind {
                    drawRect(
                        color = accent.copy(alpha = 0.55f),
                        topLeft = Offset.Zero,
                        size = Size(2.dp.toPx(), size.height)
                    )
                }
                .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
        ) {
            RenderBlocks(
                node.childrenOf(),
                contentColor.copy(alpha = 0.9f),
                linkColor,
                accent,
                bodyStyle,
                emphasizeStats
            )
        }

        is FencedCodeBlock -> CodeblockBlock(node.literal.orEmpty(), contentColor)
        is IndentedCodeBlock -> CodeblockBlock(node.literal.orEmpty(), contentColor)

        is ThematicBreak -> HorizontalDivider(
            thickness = 0.5.dp,
            color = contentColor.copy(alpha = 0.22f)
        )

        is ListItem -> RenderListItem(node, "•", contentColor, linkColor, accent, bodyStyle, emphasizeStats)

        is MdText -> Text(
            text = inlineAnnotated(node, linkColor, emphasizeStats, accent),
            style = bodyStyle,
            color = contentColor
        )

        is Document -> RenderBlocks(node.childrenOf(), contentColor, linkColor, accent, bodyStyle, emphasizeStats)
        else -> RenderBlocks(node.childrenOf(), contentColor, linkColor, accent, bodyStyle, emphasizeStats)
    }
}

/** 字面符号被还原后的载荷：只有行内内容，没有块结构 */
private data class LiteralBlock(val text: AnnotatedString)

/**
 * 列表项：符号列（固定宽度、右对齐）+ 内容列。
 *
 * 内容列自己是一个 [Column]，所以项内即使有多个块也能正确换行；
 * 换行永远回到符号列的右边缘，不会顶到最左。
 */
@Composable
private fun RenderListItem(
    item: Node,
    marker: String,
    contentColor: Color,
    linkColor: Color,
    accent: Color,
    bodyStyle: TextStyle,
    emphasizeStats: Boolean
) {
    val kids = item.childrenOf()
    // 单段落是最常见的形态：直接走行内拼装，避免多一层 Column 带来的行高抖动
    val single = kids.singleOrNull() as? Paragraph
    if (single != null) {
        ListRow(
            marker = marker,
            markerColor = contentColor.copy(alpha = 0.55f),
            body = listOf(LiteralBlock(inlineAnnotated(single, linkColor, emphasizeStats, accent))),
            contentColor = contentColor,
            linkColor = linkColor,
            accent = accent,
            bodyStyle = bodyStyle,
            emphasizeStats = emphasizeStats
        )
        return
    }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(modifier = Modifier.width(LIST_GUTTER), contentAlignment = Alignment.TopEnd) {
            Text(
                text = marker,
                style = bodyStyle,
                color = contentColor.copy(alpha = 0.55f),
                textAlign = TextAlign.End,
                modifier = Modifier.padding(end = 6.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            RenderBlocks(kids, contentColor, linkColor, accent, bodyStyle, emphasizeStats)
        }
    }
}

/** 符号列 + 内容：符号右对齐到 [LIST_GUTTER] 右边缘，正文从那里起排 */
@Composable
private fun ListRow(
    marker: String,
    markerColor: Color,
    body: List<LiteralBlock>,
    contentColor: Color,
    linkColor: Color,
    accent: Color,
    bodyStyle: TextStyle,
    emphasizeStats: Boolean
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(modifier = Modifier.width(LIST_GUTTER), contentAlignment = Alignment.TopEnd) {
            Text(
                text = marker,
                style = bodyStyle,
                color = markerColor,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(end = 6.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            body.forEach { Text(text = it.text, style = bodyStyle, color = contentColor) }
        }
    }
}

/**
 * 把 `**标签：**` 从段首摘出来。
 *
 * 只有当段首是粗体、且以冒号收尾时才算标签 —— 否则 `**强调**` 在正文中间出现时
 * 不应该被拆成两行。返回值为 null 表示"这段不是标签开头的"。
 */
private fun splitLeadingLabel(
    paragraph: Node,
    linkColor: Color,
    emphasizeStats: Boolean,
    accent: Color
): Pair<AnnotatedString, AnnotatedString?>? {
    val first = paragraph.firstChild as? StrongEmphasis ?: return null
    val raw = plainTextOf(first).trim()
    if (raw.isEmpty()) return null
    if (!raw.endsWith("：") && !raw.endsWith(":")) return null
    // 标签本身过长就是一句话而不是标签，别拆
    if (raw.length > 14) return null

    val label = raw.dropLast(1).trim()
    if (label.isEmpty()) return null

    val tail = first.next
    val body = if (tail == null) null else inlineFrom(tail, linkColor, emphasizeStats, accent)
    return AnnotatedString(label) to body?.takeIf { it.isNotBlank() }
}

/** 从节点起把后续所有兄弟节点的行内内容拼成一段 */
private fun inlineFrom(
    first: Node?,
    linkColor: Color,
    emphasizeStats: Boolean,
    accent: Color
): AnnotatedString = buildAnnotatedString {
    var n = first
    while (n != null) {
        appendInline(n, linkColor, emphasizeStats, accent)
        n = n.next
    }
}

/** 节点的纯文本（忽略所有标记） */
private fun plainTextOf(node: Node): String {
    val sb = StringBuilder()
    fun walk(n: Node) {
        if (n is MdText) sb.append(n.literal.orEmpty())
        var c = n.firstChild
        while (c != null) { walk(c); c = c.next }
    }
    walk(node)
    return sb.toString()
}

/** 段落以字面 `•` / `1.` 开头时，拆出符号与剩余内容 */
private fun matchLiteralMarker(text: AnnotatedString): Pair<String, AnnotatedString>? {
    val raw = text.text
    if (raw.isBlank()) return null
    LITERAL_BULLET.find(raw)?.let { m ->
        val rest = text.subSequence(m.range.last + 1, text.length)
        if (rest.isNotBlank()) return "•" to rest
    }
    LITERAL_ORDERED.find(raw)?.let { m ->
        val rest = text.subSequence(m.range.last + 1, text.length)
        if (rest.isNotBlank()) return m.groupValues[1] + "." to rest
    }
    return null
}

@Composable
private fun CodeblockBlock(code: String, contentColor: Color) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(8.dp),
        color = contentColor.copy(alpha = 0.08f)
    ) {
        Text(
            text = code.trimEnd('\n'),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}

/** 将块内行内节点（粗体/斜体/行内代码/链接/换行）构建为 AnnotatedString */
private fun inlineAnnotated(
    parent: Node,
    linkColor: Color,
    emphasizeStats: Boolean,
    accent: Color
): AnnotatedString = buildAnnotatedString {
    var c = parent.firstChild
    while (c != null) {
        appendInline(c, linkColor, emphasizeStats, accent)
        c = c.next
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendInline(
    node: Node,
    linkColor: Color,
    emphasizeStats: Boolean,
    accent: Color,
    autoLink: Boolean = true
) {
    when (node) {
        // 行内纯文本里的裸 URL 也做成链接：搜索来源经常以「来源：https://…」出现
        is MdText -> if (autoLink) {
            appendTextWithLinks(node.literal.orEmpty(), linkColor, emphasizeStats, accent)
        } else {
            append(node.literal.orEmpty())
        }
        is Emphasis -> node.childrenOf().forEach {
            appendInline(it, linkColor, emphasizeStats, accent, autoLink)
        }
        is StrongEmphasis -> {
            pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
            node.childrenOf().forEach { appendInline(it, linkColor, emphasizeStats, accent, autoLink) }
            pop()
        }
        is Code -> {
            pushStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    background = accent.copy(alpha = 0.10f)
                )
            )
            append(node.literal.orEmpty())
            pop()
        }
        is SoftLineBreak -> appendLine()
        is HardLineBreak -> appendLine()
        is Link -> {
            val destination = safeMarkdownLink(node.destination)
            if (destination == null) {
                // 没有目标或非白名单 scheme：只渲染文字，不生成可点击链接。
                // 模型可能输出 file:// / javascript: / intent://，直接交给 LinkAnnotation
                // 会在没有处理器时抛 ActivityNotFoundException。
                node.childrenOf().forEach {
                    appendInline(it, linkColor, emphasizeStats, accent, autoLink = false)
                }
            } else {
                withLink(LinkAnnotation.Url(destination, linkStyles(linkColor))) {
                    node.childrenOf().forEach {
                        appendInline(it, linkColor, emphasizeStats, accent, autoLink = false)
                    }
                }
            }
        }
        else -> node.childrenOf().forEach { appendInline(it, linkColor, emphasizeStats, accent, autoLink) }
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendTextWithLinks(
    text: String,
    linkColor: Color,
    emphasizeStats: Boolean,
    accent: Color
) {
    if (text.isEmpty()) return
    for (run in splitPlainTextRuns(text)) {
        val url = run.url
        if (url == null) {
            appendWithStats(run.text, emphasizeStats, accent)
        } else {
            withLink(LinkAnnotation.Url(url, linkStyles(linkColor))) {
                append(run.text)
            }
        }
    }
}

/** 量化数字单独着色：分析里的「12 个空 / 0 次 / 61%」不该和普通文字一个灰度 */
private fun androidx.compose.ui.text.AnnotatedString.Builder.appendWithStats(
    text: String,
    emphasizeStats: Boolean,
    accent: Color
) {
    if (!emphasizeStats) {
        append(text)
        return
    }
    var cursor = 0
    for (m in STAT_TOKEN.findAll(text)) {
        if (m.range.first > cursor) append(text.substring(cursor, m.range.first))
        withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Medium)) {
            append(m.value)
        }
        cursor = m.range.last + 1
    }
    if (cursor < text.length) append(text.substring(cursor))
}

private fun linkStyles(linkColor: Color): TextLinkStyles = TextLinkStyles(
    style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
    pressedStyle = SpanStyle(color = linkColor.copy(alpha = 0.6f), textDecoration = TextDecoration.Underline)
)
