// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.ai

import android.content.Context
import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.ilyskyo.blancall.data.ai.AiReplyNotifier
import com.ilyskyo.blancall.data.ai.AiStreamer
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.common.BlancallAlertDialog
import com.ilyskyo.blancall.ui.common.GlassCard
import com.ilyskyo.blancall.ui.common.MarkdownText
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
    val analysis: String
)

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
                analysis = analysis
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
    var showAnalysis by remember { mutableStateOf<AiAnalysisItem?>(null) }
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
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp),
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
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // ── 分类筛选：同一页内切换，不再依赖外部入口参数 ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("all" to stringResource(com.ilyskyo.blancall.R.string.ai_tab_all), "analysis" to stringResource(com.ilyskyo.blancall.R.string.ai_tab_analysis), "chat" to stringResource(com.ilyskyo.blancall.R.string.ai_tab_chat)).forEach { (key, label) ->
                    FilterChip(
                        selected = section == key,
                        onClick = { section = key },
                        label = { Text(label) }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // ═══ 训练分析（筛选为「对话」时不显示） ═══
                if (section != "chat" && analyses.isNotEmpty()) {
                    item(key = "analysisTitle") {
                        SectionTitle(stringResource(com.ilyskyo.blancall.R.string.ai_training_analysis))
                    }
                    items(analyses, key = { "an_${it.createdAt}" }) { item ->
                        AnalysisCard(
                            item = item,
                            dateFormat = dateFormat,
                            onClick = { showAnalysis = item },
                            onDelete = { pendingDeleteAnalysis = item }
                        )
                    }
                }

                // ═══ 对话历史（筛选为「训练分析」时不显示） ═══
                if (section != "analysis" && sessions.isNotEmpty()) {
                    item(key = "chatTitle") {
                        SectionTitle(stringResource(com.ilyskyo.blancall.R.string.ai_tab_chat))
                    }
                    items(sessions, key = { "s_${it.id}" }) { session ->
                        HistorySessionCard(
                            session = session,
                            dateFormat = dateFormat,
                            onClick = { navController.navigate("ai_resume/${session.id}") },
                            onDelete = { pendingDeleteSession = session }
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
                                emoji = "📊",
                                title = stringResource(com.ilyskyo.blancall.R.string.ai_empty_analysis),
                                subtitle = stringResource(com.ilyskyo.blancall.R.string.ai_empty_analysis_hint)
                            )
                            "chat" -> HistoryEmptyState(
                                emoji = "💬",
                                title = stringResource(com.ilyskyo.blancall.R.string.ai_empty_chat),
                                subtitle = stringResource(com.ilyskyo.blancall.R.string.ai_empty_chat_hint)
                            )
                            else -> HistoryEmptyState(
                                emoji = "🤖",
                                title = stringResource(com.ilyskyo.blancall.R.string.ai_empty_records),
                                subtitle = stringResource(com.ilyskyo.blancall.R.string.ai_empty_records_hint)
                            )
                        }
                    }
                }
            }
        }
    }

    // ── 训练分析详情 ──
    AnimatedOverlayPresence(target = showAnalysis) { item ->
        BlancallAlertDialog(
            onDismissRequest = { showAnalysis = null },
            shape = SmoothRoundedCornerShape(20.dp),
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.analysis_dialog_title, item.articleTitle)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (item.weakHints > 0 || item.strongHints > 0)
                            stringResource(
                                com.ilyskyo.blancall.R.string.analysis_hints_line,
                                item.modeLabel + " · " + dateFormat.format(Date(item.createdAt)),
                                item.weakHints, item.strongHints
                            )
                        else item.modeLabel + " · " + dateFormat.format(Date(item.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MarkdownText(item.analysis)
                }
            },
            confirmButton = {
                TextButton(onClick = { showAnalysis = null }) { Text(stringResource(com.ilyskyo.blancall.R.string.close)) }
            },
            dismissButton = {
                // 删除是破坏性动作，不能当详情弹窗的主确认键：先关详情、再走列表同一套二次确认。
                TextButton(onClick = {
                    showAnalysis = null
                    pendingDeleteAnalysis = item
                }) { Text(stringResource(com.ilyskyo.blancall.R.string.delete), color = MaterialTheme.colorScheme.error) }
            }
        )
    }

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
                    AiStreamer.remove(session.id)
                    // 会话删了，指向它的完成通知也必须撤掉，避免点开只剩「历史不存在」
                    AiReplyNotifier.cancel(context, session.id)
                    scope.launch {
                        deleteAiHistory(context, session.id)
                        refresh()
                    }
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
                    scope.launch {
                        deleteAiAnalysis(context, item.createdAt)
                        refresh()
                    }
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

/** 空态（三个筛选视图共用）：大号符号 + 主文案 + 淡色说明（居中排版） */
@Composable
private fun HistoryEmptyState(emoji: String, title: String, subtitle: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(emoji, fontSize = 40.sp)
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

/** 历史会话卡片：标题 + 时间 + 消息数 + 最后消息预览 + 删除 */
@Composable
private fun HistorySessionCard(
    session: AiHistorySession,
    dateFormat: SimpleDateFormat,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val deleteDescription = stringResource(com.ilyskyo.blancall.R.string.delete)
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(24.dp),
        onClick = onClick
    ) {
        Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    session.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    dateFormat.format(Date(session.createdAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (session.ongoing) {
                        if (session.preview.isNotBlank()) session.preview + " ▍" else stringResource(com.ilyskyo.blancall.R.string.ai_answering)
                    } else if (session.preview.isNotBlank()) {
                        session.preview
                    } else stringResource(com.ilyskyo.blancall.R.string.ai_empty_chat_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = deleteDescription,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (session.ongoing) stringResource(com.ilyskyo.blancall.R.string.ai_generating) else stringResource(com.ilyskyo.blancall.R.string.ai_messages_count, session.messageCount),
                style = MaterialTheme.typography.labelSmall,
                color = if (session.ongoing) MaterialTheme.colorScheme.tertiary
                else MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** 训练分析卡片：文章名 + 时间 + 预览 + 删除 */
@Composable
private fun AnalysisCard(
    item: AiAnalysisItem,
    dateFormat: SimpleDateFormat,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val deleteDescription = stringResource(com.ilyskyo.blancall.R.string.delete)
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(24.dp),
        onClick = onClick
    ) {
        Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(com.ilyskyo.blancall.R.string.analysis_dialog_title, item.articleTitle),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    dateFormat.format(Date(item.createdAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.preview.ifBlank { stringResource(com.ilyskyo.blancall.R.string.ai_empty_analysis_text) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = deleteDescription,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}