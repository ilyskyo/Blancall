// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ilyskyo.blancall.ui.common.MarkdownText
import com.ilyskyo.blancall.ui.common.rememberConfirmHaptic
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape

/**
 * AI 对话消息：用户右（主色胶囊）/ AI 左（**通栏正文，无气泡**）/ 错误（淡红卡片）。
 *
 * AI 侧刻意不套气泡：主流聊天客户端（ChatGPT / Claude / Gemini）都把回答铺成正文，
 * 一句话以上的内容装进灰色方块后，左右边距、行宽、代码块全被气泡二次收缩，
 * 长回答读起来像在啃一段引用。用户消息保留胶囊，是为了让「谁在说」一眼可分。
 *
 * @param onLongClick 长按打开该条消息的操作菜单（复制 / 编辑 / 重新生成）。
 *   这里**只**响应长按：单击不做事 —— 旧版单击即复制，用户想拖动滚动或点正文里的链接时
 *   会莫名弹一条「已复制」，而真正的多操作入口反而藏得更深。
 */
@Composable
fun AiBubble(
    role: String,
    content: String,
    isStreaming: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null
) {
    val isUser = role == "user"
    val isError = role == "error"
    val confirmHaptic = rememberConfirmHaptic()
    val actionLabel = stringResource(com.ilyskyo.blancall.R.string.ai_message_actions)
    val longPress = onLongClick

    // 长按手势 + 读屏「长按」动作。不注册单击：正文里的链接与文本选择不能被抢事件。
    val pressModifier = if (longPress != null) {
        Modifier
            .pointerInput(longPress) {
                detectTapGestures(onLongPress = {
                    confirmHaptic()
                    longPress()
                })
            }
            .semantics {
                onLongClick(label = actionLabel) {
                    confirmHaptic()
                    longPress()
                    true
                }
            }
    } else Modifier

    when {
        // ── 用户：右侧胶囊 ──
        isUser -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                shape = SmoothRoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .then(pressModifier)
            ) {
                Text(
                    text = content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }

        // ── 错误：淡红卡片 + 重试 ──
        isError -> Surface(
            shape = SmoothRoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)) {
                Text(
                    text = content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                if (onRetry != null) {
                    TextButton(
                        onClick = onRetry,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                    ) {
                        Text(
                            stringResource(com.ilyskyo.blancall.R.string.retry),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // ── AI / 提示：通栏正文 ──
        else -> {
            // 空气泡什么都不画：流式回答还没吐字时，页面上由列表末尾的「三个呼吸点 + 状态」
            // 承担等待反馈，这里再画一根光标就是同一件事说两遍。
            if (content.isBlank()) return
            val bodyStyle = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 15.sp,
                lineHeight = 25.sp
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(pressModifier)
            ) {
                if (isStreaming) {
                    StreamingText(content = content, style = bodyStyle)
                } else {
                    MarkdownText(
                        markdown = content,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        bodyStyle = bodyStyle
                    )
                }
            }
        }
    }
}

/** 流式输出中的正文：末尾跟一根自绘竖条光标（不用 ▍ 之类排版字符）。 */
@Composable
private fun StreamingText(content: String, style: TextStyle) {
    val cursorColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val annotated = remember(content) {
        buildAnnotatedString {
            append(content)
            appendInlineContent(CURSOR_KEY, CURSOR_PLACEHOLDER)
        }
    }
    val inline = remember(cursorColor) {
        mapOf(
            CURSOR_KEY to InlineTextContent(
                Placeholder(
                    width = 3.sp,
                    height = 15.sp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                )
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(15.dp)
                        .padding(vertical = 1.dp)
                        .background(cursorColor, RoundedCornerShape(1.5.dp))
                )
            }
        )
    }
    Text(
        text = annotated,
        style = style,
        color = MaterialTheme.colorScheme.onSurface,
        inlineContent = inline
    )
}

private const val CURSOR_KEY = "ai_stream_cursor"
private val CURSOR_PLACEHOLDER = "\uFFFC"
