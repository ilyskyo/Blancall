// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.ilyskyo.blancall.R
import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.common.BlancallAlertDialog
import com.ilyskyo.blancall.ui.common.MarkdownText
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 训练分析详情页。
 *
 * 以前这里是一个 AlertDialog —— 对话确认框的尺寸装不下三百字，四边 24dp 顶着，
 * 正文只能一整坨往下排，标题和元信息挤成两行小字，成绩干脆没地方放。
 * 单开一页之后：成绩能提到顶部做成一组数字，正文有了左右留白和真正的块间距，
 * 长文可以正常滚动，删除也能放在标题栏而不是跟正文抢底部按钮。
 *
 * @param createdAt 分析文件的落盘时间戳，同时是文件名与主键
 */
@Composable
fun AiAnalysisScreen(navController: NavController, createdAt: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dateFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    var item by remember { mutableStateOf<AiAnalysisItem?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf(false) }

    LaunchedEffect(createdAt) {
        item = withContext(Dispatchers.IO) { loadAiAnalyses(context) }
            .firstOrNull { it.createdAt == createdAt }
        loaded = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
        ) {
            // ── 标题栏：返回 / 标题 / 删除（破坏性动作放这里，不占正文底部） ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = { navController.popBackStack() })
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.ai_training_analysis),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                if (item != null) {
                    TextButton(onClick = { pendingDelete = true }) {
                        Text(
                            text = stringResource(R.string.delete),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            val current = item
            when {
                current == null && !loaded -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.width(22.dp), strokeWidth = 2.dp)
                }

                current == null -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.analysis_not_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                else -> Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    // 元信息：文章 · 模式 · 时间
                    Text(
                        text = listOf(
                            current.articleTitle,
                            current.modeLabel,
                            dateFormat.format(Date(current.createdAt))
                        ).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp)
                    )

                    if (current.hasScore) {
                        AnalysisScoreStrip(
                            item = current,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Spacer(Modifier.height(18.dp))
                    }

                    MarkdownText(
                        markdown = current.analysis,
                        bodyStyle = MaterialTheme.typography.bodyLarge,
                        emphasizeStats = true,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    Spacer(Modifier.height(36.dp))
                }
            }
        }
    }

    // 删除二次确认：与列表页同一个确认串，避免"列表删要确认、详情删不用"的不一致
    AnimatedOverlayPresence(visible = pendingDelete) {
        BlancallAlertDialog(
            onDismissRequest = { pendingDelete = false },
            shape = SmoothRoundedCornerShape(20.dp),
            title = { Text(stringResource(R.string.ai_delete_analysis_title)) },
            text = { Text(stringResource(R.string.ai_delete_analysis_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = false
                    scope.launch {
                        deleteAiAnalysis(context, createdAt)
                        navController.popBackStack()
                    }
                }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

/**
 * 成绩条：一次训练的三个数，正文里不必再重复。
 *
 * 三个格子的语义随模式变 —— 反向默写按「句」统计、百分数是综合得分；
 * 挖空类按「空」统计、百分数是平均相似度。标签跟着 [AiAnalysisItem.modeKey] 走。
 */
@Composable
private fun AnalysisScoreStrip(item: AiAnalysisItem, modifier: Modifier = Modifier) {
    val isReverse = item.modeKey == "REVERSE"
    val total = item.clozeTotal.coerceAtLeast(0)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ScoreCell(
                value = item.clozeCorrect.coerceAtLeast(0).toString(),
                suffix = if (total > 0) "/$total" else null,
                label = stringResource(R.string.analysis_stat_correct),
                highlight = true,
                modifier = Modifier.weight(1f)
            )
            CellDivider()
            ScoreCell(
                value = item.scorePercent.coerceAtLeast(0).toString(),
                suffix = "%",
                label = stringResource(
                    if (isReverse) R.string.analysis_stat_overall else R.string.analysis_stat_similarity
                ),
                modifier = Modifier.weight(1f)
            )
            CellDivider()
            ScoreCell(
                value = (item.weakHints + item.strongHints).toString(),
                suffix = null,
                label = stringResource(R.string.analysis_stat_hints),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ScoreCell(
    value: String,
    suffix: String?,
    label: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontSize = 22.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (highlight) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface
            )
            if (suffix != null) {
                Text(
                    text = suffix,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 1.dp, bottom = 3.dp)
                )
            }
        }
        Text(
            text = label,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 3.dp)
        )
    }
}

@Composable
private fun CellDivider() {
    Box(
        modifier = Modifier
            .width(0.5.dp)
            .height(30.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    )
}
