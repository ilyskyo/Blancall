// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.ai

import android.content.Context
import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.ilyskyo.blancall.data.ai.AiReplyNotifier
import com.ilyskyo.blancall.data.ai.AiStreamer
import com.ilyskyo.blancall.ui.common.AppIcon
import com.ilyskyo.blancall.ui.common.AppIconKind
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.common.BlancallAlertDialog
import com.ilyskyo.blancall.ui.common.GlassCard
import com.ilyskyo.blancall.ui.common.MarkdownText
import com.ilyskyo.blancall.ui.common.MotionFade
import com.ilyskyo.blancall.ui.common.PressTier
import com.ilyskyo.blancall.ui.common.pressFeedback
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 历史会话摘要（列表页用） */
data class AiHistorySession(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val messageCount: Int,
    val preview: String,
    val ongoing: Boolean = false
)

/** 历史会话中的单条消息 */
data class AiHistoryMessage(val role: String, val content: String)

/** 训练分析条目（训练分析文件读取结果） */
data class AiAnalysisItem(
    val createdAt: Long,
    val articleId: Long,
    val articleTitle: String,
    val modeLabel: String,
    val weakHints: Int,
    val strongHints: Int,
    val preview: String,
    val analysis: String,
    /** 本次训练的空/句总数；-1 = 旧版本文件没有这个字段 */
    val clozeTotal: Int = -1,
    /** 正确数；-1 = 未知 */
    val clozeCorrect: Int = -1,
    /** 百分制成绩（反向默写为综合得分，其余为平均相似度）；-1 = 未知 */
    val scorePercent: Int = -1,
    /** 练习模式原始名（SENTENCE / WORD / REVERSE）；空 = 旧文件没有这个字段 */
    val modeKey: String = ""
) {
    /** 有没有可展示的成绩：旧文件读出来是 -1，详情页据此隐藏成绩条 */
    val hasScore: Boolean get() = scorePercent >= 0 || clozeTotal > 0
}

/** 列表预览：去掉 Markdown 标记，链接只留可读文字，避免历史卡片直接暴露 [标题](url) 源码 */
private fun cleanPreview(raw: String): String = raw
    .replace(Regex("""!\[([^\]]*)\]\([^)]+\)""")) { it.groupValues[1] }
    .replace(Regex("""\[([^\]]+)\]\([^)]+\)""")) { it.groupValues[1] }
    .replace(Regex("""[#*`>]"""), "")
    .replace(Regex("""\s+"""), " ")
    .trim()
    .take(110)

/** 读取全部历史会话（按时间倒序）；无历史返回空列表 */
fun loadAiHistorySessions(context: Context): List<AiHistorySession> {
    val dir = File(context.filesDir, "ai_history")
    if (!dir.exists()) return emptyList()
    val sessions = dir.listFiles { f -> f.name.endsWith(".json") }?.mapNotNull { file ->
        try {
            val json = JSONObject(file.readText())
            val msgs = json.optJSONArray("messages") ?: JSONArray()
            val lastContent = (0 until msgs.length()).mapNotNull { i ->
                msgs.optJSONObject(i)?.optString("content")
            }.lastOrNull { it.isNotBlank() } ?: ""
            AiHistorySession(
                id = json.optLong("id", 0L),
                title = json.optString("title", context.getString(com.ilyskyo.blancall.R.string.ai_chat_title)),
                createdAt = json.optLong("createdAt", 0L),
                messageCount = msgs.length(),
                preview = cleanPreview(lastContent)
            )
        } catch (_: Exception) { null }
    }?.sortedByDescending { it.createdAt } ?: emptyList()
    return sessions
}

/** 删除某个历史会话文件（含原子写留下的备份与临时文件）；IO 线程执行 */
suspend fun deleteAiHistory(context: Context, sessionId: Long) = withContext(Dispatchers.IO) {
    // 与后台落盘共用同一把锁：删除必须发生在一次写入之后，不能删完又被写回来
    AiStreamer.writeSessionFileLock(sessionId) {
        val dir = File(context.filesDir, "ai_history")
        val base = File(dir, "$sessionId.json")
        runCatching {
            base.delete()
            File(dir, "$sessionId.json.bak").delete()
            File(dir, "$sessionId.json.tmp").delete()
        }
    }
}

/** 读取历史会话的完整数据（文章 ids + 消息），用于「继续对话」恢复上下文；不存在或损坏返回 null */
fun loadAiSessionData(context: Context, sessionId: Long): Pair<List<Long>, List<AiHistoryMessage>>? {
    return try {
        val file = File(context.filesDir, "ai_history/$sessionId.json")
        if (!file.exists()) return null
        val json = JSONObject(file.readText())
        val ids = json.optJSONArray("articleIds")?.let { arr ->
            (0 until arr.length()).mapNotNull { i -> arr.optLong(i, 0L).takeIf { it > 0 } }
        } ?: emptyList()
        val msgs = json.optJSONArray("messages") ?: JSONArray()
        val list = (0 until msgs.length()).mapNotNull { i ->
            val m = msgs.optJSONObject(i) ?: return@mapNotNull null
            val role = m.optString("role", "")
            val content = m.optString("content", "")
            if (content.isBlank()) null else AiHistoryMessage(role, content)
        }
        ids to list
    } catch (_: Exception) {
        null
    }
}

// ── 训练分析 ──

/** 读取全部训练分析（按时间倒序） */
fun loadAiAnalyses(context: Context): List<AiAnalysisItem> {
    val dir = File(context.filesDir, "ai_analysis")
    if (!dir.exists()) return emptyList()
    return dir.listFiles { f -> f.name.endsWith(".json") }?.mapNotNull { file ->
        try {
            val json = JSONObject(file.readText())
            val analysis = json.optString("analysis", "")
            AiAnalysisItem(
                createdAt = json.optLong("createdAt", 0L),
                articleId = json.optLong("articleId", 0L),
                articleTitle = json.optString("articleTitle", context.getString(com.ilyskyo.blancall.R.string.untitled_article)),
                modeLabel = json.optString("modeLabel", ""),
                weakHints = json.optInt("weakHints", 0),
                strongHints = json.optInt("strongHints", 0),
                preview = cleanPreview(analysis),
                analysis = analysis,
                // 旧文件没有这三项：默认 -1 表示「成绩未知」，详情页据此不画成绩条
                clozeTotal = json.optInt("clozeTotal", -1),
                clozeCorrect = json.optInt("clozeCorrect", -1),
                scorePercent = json.optInt("scorePercent", -1),
                modeKey = json.optString("modeKey", "")
            )
        } catch (_: Exception) { null }
    }?.sortedByDescending { it.createdAt } ?: emptyList()
}

/** 删除某条训练分析（含原子写留下的备份与临时文件）；IO 线程执行 */
suspend fun deleteAiAnalysis(context: Context, createdAt: Long) = withContext(Dispatchers.IO) {
    val dir = File(context.filesDir, "ai_analysis")
    runCatching {
        File(dir, "$createdAt.json").delete()
        File(dir, "$createdAt.json.bak").delete()
        File(dir, "$createdAt.json.tmp").delete()
    }
}

/** 当前"进行中"的 AI 回答会话（由应用级 AiStreamer 提供），合并进历史列表 */
private fun ongoingSessions(): List<AiHistorySession> =
    AiStreamer.activeSessions().mapNotNull { id ->
        val meta = AiStreamer.metaOf(id) ?: return@mapNotNull null
        val st = AiStreamer.stateOf(id)?.value
        AiHistorySession(
            id = id,
            title = meta.title,
            createdAt = meta.sessionId,
            messageCount = 2,
            preview = cleanPreview(st?.text.orEmpty()),
            ongoing = true
        )
    }

/**
 * AI 历史页：训练分析 + 对话历史（含进行中会话），支持删除。
 *
 * @param initialSection "analysis" 时只显示训练分析区块（供「查看全部训练分析」入口）；
 *                       默认 "all" 显示训练分析 + 对话历史。
 */
@Composable
fun AiHistoryScreen(
    navController: NavController,
    onBack: (() -> Unit)? = null,
    initialSection: String = "all"
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dateFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    // 页面内筛选（全部 / 训练分析 / 对话）：进入时按 initialSection 预选；切换后随重建保留
    var section by rememberSaveable {
        mutableStateOf(if (initialSection == "analysis") "analysis" else "all")
    }

    var sessions by remember { mutableStateOf<List<AiHistorySession>>(emptyList()) }
    var analyses by remember { mutableStateOf<List<AiAnalysisItem>>(emptyList()) }
    var pendingDeleteSession by remember { mutableStateOf<AiHistorySession?>(null) }
    var pendingDeleteAnalysis by remember { mutableStateOf<AiAnalysisItem?>(null) }

    // 磁盘会话/分析文件的 mtime 快照：轮询时先比对，无变化则跳过全量读取（降耗）
    var lastSessionMtimes by remember { mutableStateOf<Map<String, Long>?>(null) }
    var lastAnalysisMtimes by remember { mutableStateOf<Map<String, Long>?>(null) }

    /** 读取目录下 *.json 文件的 mtime 快照 */
    fun dirMtimes(dir: File): Map<String, Long> =
        dir.listFiles { f -> f.name.endsWith(".json") }
            ?.associate { it.name to it.lastModified() }
            ?: emptyMap()

    suspend fun refresh(force: Boolean = false) {
        val sessionDir = File(context.filesDir, "ai_history")
        val analysisDir = File(context.filesDir, "ai_analysis")
        // mtime 未变化且非强制：跳过磁盘全量读取
        val sessionMtimes = withContext(Dispatchers.IO) { dirMtimes(sessionDir) }
        val analysisMtimes = withContext(Dispatchers.IO) { dirMtimes(analysisDir) }
        val sessionsChanged = force || lastSessionMtimes != sessionMtimes
        val analysesChanged = force || lastAnalysisMtimes != analysisMtimes
        val disk = if (sessionsChanged) withContext(Dispatchers.IO) { loadAiHistorySessions(context) }
        else sessions.filterNot { it.ongoing }
        val al = if (analysesChanged) withContext(Dispatchers.IO) { loadAiAnalyses(context) }
        else analyses
        // 进行中会话只在内存里，磁盘 mtime 不会变；必须每次重算预览，否则历史页的流式文字是死的
        val ongoing = ongoingSessions()
        sessions = (ongoing + disk).distinctBy { it.id }
        analyses = al
        lastSessionMtimes = sessionMtimes
        lastAnalysisMtimes = analysisMtimes
    }

    // 卡片里的 ⋯ 已经做过一次确认，这里直接执行；
    // 详情页的「删除」也复用同一份实现，避免两处删除逻辑各自演化。
    val deleteSessionNow: (AiHistorySession) -> Unit = { session ->
        AiStreamer.remove(session.id)
        // 会话删了，指向它的完成通知也必须撤掉，避免点开只剩「历史不存在」
        AiReplyNotifier.cancel(context, session.id)
        scope.launch {
            deleteAiHistory(context, session.id)
            refresh()
        }
    }
    val deleteAnalysisNow: (AiAnalysisItem) -> Unit = { item ->
        scope.launch {
            deleteAiAnalysis(context, item.createdAt)
            refresh()
        }
    }

    LaunchedEffect(Unit) {
        refresh(force = true)
        // 只有存在进行中会话时才轮询；页面开着不可能新发起会话，空闲时不做无意义唤醒。
        var followedOngoing = false
        while (AiStreamer.activeSessions().isNotEmpty()) {
            followedOngoing = true
            delay(1500)
            refresh()
        }
        if (followedOngoing) {
            // 完成态与落盘之间有一个很短的窗口：补几次强制读取，确保刚完成的会话出现在磁盘列表里
            repeat(3) {
                delay(400)
                refresh(force = true)
            }
        } else if (AiStreamer.metaOfAll().isNotEmpty()) {
            // 进门那一刻可能刚好有会话完成（内存态还在、磁盘快照晚一拍）：再补一次
            delay(500)
            refresh(force = true)
        }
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
            // ── 顶部标题栏（返回 + 标题，标题随当前筛选联动） ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = { onBack?.invoke() ?: navController.popBackStack() })
                Spacer(Modifier.width(12.dp))
                Text(
                    when (section) {
                        "analysis" -> stringResource(com.ilyskyo.blancall.R.string.ai_training_analysis)
                        "chat" -> stringResource(com.ilyskyo.blancall.R.string.ai_history_title)
                        else -> stringResource(com.ilyskyo.blancall.R.string.ai_history_title)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
            }

            // ── 分类筛选：胶囊分段控件。三个 FilterChip 并排是筛选器的语言，
            //    这里其实是「同一页的三个视图」，行为上更像分段切换，形态也该跟着变。
            SegmentedTabs(
                items = listOf(
                    "all" to stringResource(com.ilyskyo.blancall.R.string.ai_tab_all),
                    "analysis" to stringResource(com.ilyskyo.blancall.R.string.ai_tab_analysis),
                    "chat" to stringResource(com.ilyskyo.blancall.R.string.ai_tab_chat)
                ),
                selected = section,
                onSelect = { section = it }
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // ═══ 训练分析（筛选为「对话」时不显示） ═══
                if (section != "chat" && analyses.isNotEmpty()) {
                    item(key = "analysisTitle") {
                        SectionTitle(stringResource(com.ilyskyo.blancall.R.string.ai_training_analysis))
                    }
                    items(analyses, key = { "an_${it.createdAt}" }) { item ->
                        HistoryCard(
                            title = stringResource(
                                com.ilyskyo.blancall.R.string.analysis_dialog_title,
                                item.articleTitle
                            ),
                            time = dateFormat.format(Date(item.createdAt)),
                            preview = item.preview.ifBlank {
                                stringResource(com.ilyskyo.blancall.R.string.ai_empty_analysis_text)
                            },
                            status = null,
                            statusColor = MaterialTheme.colorScheme.primary,
                            deleteConfirm = stringResource(com.ilyskyo.blancall.R.string.ai_delete_analysis_confirm),
                            onClick = { navController.navigate("ai_analysis/${item.createdAt}") },
                            onDelete = { deleteAnalysisNow(item) }
                        )
                    }
                }

                // ═══ 对话历史（筛选为「训练分析」时不显示） ═══
                if (section != "analysis" && sessions.isNotEmpty()) {
                    item(key = "chatTitle") {
                        SectionTitle(stringResource(com.ilyskyo.blancall.R.string.ai_tab_chat))
                    }
                    items(sessions, key = { "s_${it.id}" }) { session ->
                        HistoryCard(
                            title = session.title,
                            time = dateFormat.format(Date(session.createdAt)),
                            preview = if (session.ongoing) {
                                // 进行中的会话：预览后跟省略号，表示文字还没写完
                                if (session.preview.isNotBlank()) session.preview + "…"
                                else stringResource(com.ilyskyo.blancall.R.string.ai_answering)
                            } else if (session.preview.isNotBlank()) {
                                session.preview
                            } else {
                                stringResource(com.ilyskyo.blancall.R.string.ai_empty_chat_text)
                            },
                            status = if (session.ongoing) {
                                stringResource(com.ilyskyo.blancall.R.string.ai_generating)
                            } else {
                                stringResource(com.ilyskyo.blancall.R.string.ai_messages_count, session.messageCount)
                            },
                            statusColor = if (session.ongoing) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.primary,
                            deleteConfirm = stringResource(com.ilyskyo.blancall.R.string.ai_delete_session_confirm),
                            onClick = { navController.navigate("ai_resume/${session.id}") },
                            onDelete = { deleteSessionNow(session) }
                        )
                    }
                }

                // ═══ 空态：按当前筛选给出对应文案 ═══
                val bothEmpty = sessions.isEmpty() && analyses.isEmpty()
                if ((section == "all" && bothEmpty) ||
                    (section == "analysis" && analyses.isEmpty()) ||
                    (section == "chat" && sessions.isEmpty())
                ) {
                    item(key = "empty") {
                        when (section) {
                            "analysis" -> HistoryEmptyState(
                                icon = AppIconKind.Insights,
                                title = stringResource(com.ilyskyo.blancall.R.string.ai_empty_analysis),
                                subtitle = stringResource(com.ilyskyo.blancall.R.string.ai_empty_analysis_hint)
                            )
                            "chat" -> HistoryEmptyState(
                                icon = AppIconKind.Inbox,
                                title = stringResource(com.ilyskyo.blancall.R.string.ai_empty_chat),
                                subtitle = stringResource(com.ilyskyo.blancall.R.string.ai_empty_chat_hint)
                            )
                            else -> HistoryEmptyState(
                                icon = AppIconKind.Articles,
                                title = stringResource(com.ilyskyo.blancall.R.string.ai_empty_records),
                                subtitle = stringResource(com.ilyskyo.blancall.R.string.ai_empty_records_hint)
                            )
                        }
                    }
                }
            }
        }
    }

    // ── 训练分析详情：独立页面（不再是弹窗，见 AiAnalysisScreen 的注释） ──

    // ── 删除会话确认 ──
    AnimatedOverlayPresence(target = pendingDeleteSession) { session ->
        BlancallAlertDialog(
            onDismissRequest = { pendingDeleteSession = null },
            shape = SmoothRoundedCornerShape(20.dp),
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_delete_session_title)) },
            text = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_delete_session_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteSession = null
                    deleteSessionNow(session)
                }) { Text(stringResource(com.ilyskyo.blancall.R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSession = null }) { Text(stringResource(com.ilyskyo.blancall.R.string.cancel)) }
            }
        )
    }

    // ── 删除分析确认 ──
    AnimatedOverlayPresence(target = pendingDeleteAnalysis) { item ->
        BlancallAlertDialog(
            onDismissRequest = { pendingDeleteAnalysis = null },
            shape = SmoothRoundedCornerShape(20.dp),
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_delete_analysis_title)) },
            text = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_delete_analysis_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteAnalysis = null
                    deleteAnalysisNow(item)
                }) { Text(stringResource(com.ilyskyo.blancall.R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteAnalysis = null }) { Text(stringResource(com.ilyskyo.blancall.R.string.cancel)) }
            }
        )
    }
}

/** 分区小标题 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp)
    )
}

/**
 * 空态（三个筛选视图共用）：图标 + 主文案 + 淡色说明。
 *
 * 原来这里是一个 40sp 的 emoji。emoji 在六种语言下字形各不相同、
 * 也会跟着系统字体变彩色，和整页单色线稿的图标语言是两套东西。
 */
@Composable
private fun HistoryEmptyState(icon: AppIconKind, title: String, subtitle: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AppIcon(
            kind = icon,
            modifier = Modifier.size(34.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp)
        )
    }
}

/**
 * 历史条目卡片（会话 / 训练分析共用版式）：标题 + 时间 + 预览 + 状态，行尾 ⋯ 删除。
 *
 * 删除不再常驻一个红叉：列表里每条都挂一颗红色图标，整页看起来像「批量删除」工具。
 * ⋯ 只有一颗低对比圆点，点开就是确认框 —— 中间不再夹一层菜单。
 */
@Composable
private fun HistoryCard(
    title: String,
    time: String,
    preview: String,
    status: String?,
    statusColor: androidx.compose.ui.graphics.Color,
    deleteConfirm: String,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    var deleteOpen by remember { mutableStateOf(false) }
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(16.dp),
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        onClick = onClick
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        time,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (status != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        status,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
            }
            val moreSrc = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .pressFeedback(moreSrc, PressTier.Plain)
                    .clickable(interactionSource = moreSrc, indication = null) { deleteOpen = true },
                contentAlignment = Alignment.Center
            ) {
                AppIcon(
                    kind = AppIconKind.MoreVert,
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }

    AnimatedOverlayPresence(visible = deleteOpen) {
        BlancallAlertDialog(
            onDismissRequest = { deleteOpen = false },
            shape = SmoothRoundedCornerShape(24.dp),
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.delete_config_title)) },
            text = { Text(deleteConfirm) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete()
                    deleteOpen = false
                }) {
                    Text(
                        stringResource(com.ilyskyo.blancall.R.string.delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteOpen = false }) {
                    Text(stringResource(com.ilyskyo.blancall.R.string.cancel))
                }
            }
        )
    }
}

/**
 * 胶囊分段控件：三段文字、选中项浮起一层底色。
 *
 * 不用 FilterChip：那三个并排的胶囊是「筛选条件」的意思（可以多选、可以取消），
 * 而这里只有一个视图维度、必选其一 —— 形态应该读起来就是「分段」。
 */
@Composable
private fun SegmentedTabs(
    items: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(SmoothRoundedCornerShape(11.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        items.forEach { (key, label) ->
            val active = key == selected
            val bg by animateColorAsState(
                targetValue = if (active) MaterialTheme.colorScheme.surface
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0f),
                animationSpec = MotionFade.color(MotionFade.tabCross),
                label = "segmentBg"
            )
            val fg by animateColorAsState(
                targetValue = if (active) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = MotionFade.color(MotionFade.tabCross),
                label = "segmentFg"
            )
            val src = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(SmoothRoundedCornerShape(9.dp))
                    .background(bg)
                    .pressFeedback(src, PressTier.Plain)
                    .clickable(interactionSource = src, indication = null) { onSelect(key) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = fg)
            }
        }
    }
}
