// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.ai

import androidx.compose.ui.res.stringResource

import com.ilyskyo.blancall.ui.common.MarkdownText
import com.ilyskyo.blancall.ui.common.rememberConfirmHaptic
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape

/**
 * AI 对话气泡（公共组件）：用户右（主色）/ AI 左（浅色）/ 错误（红色）。
 * 用于 AI 对话页与历史对话查看页。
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
    val containerColor = when {
        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
        isUser -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    }
    val contentColor = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // 气泡圆角：同侧小角（聊天气泡语言）
    val shape = SmoothRoundedCornerShape(
        topStart = 16.dp,
        topEnd = 16.dp,
        bottomStart = if (isUser) 16.dp else 4.dp,
        bottomEnd = if (isUser) 4.dp else 16.dp
    )
    // 长按统一带触感反馈
    val confirmHaptic = rememberConfirmHaptic()
    val actionLabel = stringResource(com.ilyskyo.blancall.R.string.ai_message_actions)
    val longPress = onLongClick

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = shape,
            color = containerColor,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            ),
            modifier = Modifier
                .widthIn(max = 480.dp)
                .then(
                    // 只用长按手势：不注册点击，气泡里的链接/文本选择不会被抢事件；
                    // 读屏用户通过语义里的「长按」动作进入同一菜单。
                    if (longPress != null) Modifier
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
                    else Modifier
                )
        ) {
            // AI 内容支持 Markdown 渲染；流式中用纯文本（避免每 token 整体 re-parse 卡顿），完成后只解析一次
            if (!isUser && !isError && content.isNotBlank()) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    if (isStreaming) {
                        Text(
                            text = content + " ▍",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        MarkdownText(
                            markdown = content,
                            contentColor = contentColor
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        // 流式生成中：尾部光标提示
                        text = content + if (isStreaming && content.isNotEmpty()) " ▍" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                        maxLines = Int.MAX_VALUE,
                        overflow = TextOverflow.Clip
                    )
                    // 错误气泡：一键重发（复用最近一次失败的 user 文本）
                    if (isError && onRetry != null) {
                        TextButton(
                            onClick = onRetry,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                        ) {
                            Text(stringResource(com.ilyskyo.blancall.R.string.retry),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
