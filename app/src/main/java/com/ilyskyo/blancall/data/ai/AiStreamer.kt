// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.data.ai

import android.content.Context
import android.util.Log
import com.ilyskyo.blancall.R
import com.ilyskyo.blancall.util.AtomicFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 应用级 AI 流式回答管理器（单例，多会话并发）：
 * - 每个会话（sessionId）拥有独立的流式 Job 与状态，互不取消；
 * - AI 回答在应用作用域运行：对话页退出（ViewModel 销毁）后回答依然继续；
 * - 会话完成（或出错）时自动落盘历史到 ai_history/<sessionId>.json；
 * - 历史页可列出"进行中"会话（[activeSessions]）并持续追踪。
 */
object AiStreamer {

    /**
     * 流式状态：累计文本 + 是否完成 +（成功/失败）消息。
     * [stopped] 表示用户主动停止（或会话被删除），与网络失败区分：停止仍保留已生成正文，
     * 且不再提示「重试」——用户已经做出选择。
     */
    data class StreamState(
        val text: String,
        val complete: Boolean,
        val error: String? = null,
        val stopped: Boolean = false
    )

    /** 一次完整会话的元信息（供完成时持久化） */
    data class SessionMeta(
        val sessionId: Long,
        val articleIds: List<Long>,
        val title: String,
        val userMessage: String,
        /** 发起本次请求时的完整对话历史（含本次 user，不含 system/新回复） */
        val historyMessages: List<AiClient.ChatMessage> = emptyList()
    )

    private class StreamEntry(
        val state: MutableStateFlow<StreamState>,
        val meta: SessionMeta,
        @Volatile var completedAt: Long? = null,
        /**
         * stop/remove 与增量写入共用同一把对象锁：停止后绝不能再被一个在途增量覆盖成「生成中」。
         */
        var stopRequested: Boolean = false
    ) {
        var job: Job? = null
    }

    private val sessions = ConcurrentHashMap<Long, StreamEntry>()

    /**
     * 每个会话一把真实的锁对象。
     * 旧实现写的是 `synchronized("ai_history_$sessionId")` —— 插值字符串每次都是新对象，
     * 两处「加锁」其实各锁各的，文件写锁从未生效。
     */
    private val fileLocks = ConcurrentHashMap<Long, Any>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 完成会话的内存保留时长：过期后自动清理，防内存增长。
     * 从 5 分钟放宽到 30 分钟：关闭「保存与 AI 的对话」的用户点到完成通知时，
     * 只能靠这份内存态恢复内容，5 分钟对「后台放一会儿再回来看」太短。
     */
    private val COMPLETED_RETENTION_MS = 30 * 60 * 1000L

    /**
     * 启动（或取代）某个会话的一次流式回答。
     * 不同 [sessionId] 的会话互不影响，可同时后台生成。
     * @return 该会话自己的状态流（订阅它获取增量）
     */
    fun start(
        sessionId: Long,
        appContext: Context,
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<AiClient.ChatMessage>,
        session: SessionMeta
    ): StateFlow<StreamState> {
        prune()
        // 同一会话重复发起：取消旧回答（覆盖语义）
        return startInternal(sessionId, appContext, baseUrl, apiKey, model, messages, session)
    }

    private fun startInternal(
        sessionId: Long,
        appContext: Context,
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<AiClient.ChatMessage>,
        session: SessionMeta
    ): StateFlow<StreamState> {
        cancelInternal(sessionId)
        // 请求由界面发起，此时应用一定在前台；先登记前后台跟踪，避免完成时把前台误判成后台
        AiReplyNotifier.ensureTracking(appContext, assumeForeground = true)
        val state = MutableStateFlow(StreamState("", complete = false))
        val entry = StreamEntry(state, session)
        entry.job = scope.launch {
            val sb = StringBuilder()
            try {
                val completed = withTimeoutOrNull(STREAM_TIMEOUT_MS) {
                    AiClient.streamChat(baseUrl, apiKey, model, messages)
                        .collect { delta ->
                            synchronized(entry) {
                                // 停止后到达的增量一律丢弃：否则会把「已停止」覆盖回「生成中」
                                if (entry.stopRequested) throw kotlinx.coroutines.CancellationException("stopped")
                                sb.append(delta)
                                entry.state.value = StreamState(sb.toString(), complete = false)
                            }
                        }
                    true
                } ?: false
                synchronized(entry) {
                    if (entry.stopRequested) return@launch
                    entry.state.value = if (completed) {
                        StreamState(sb.toString(), complete = true)
                    } else {
                        StreamState(
                            sb.toString(), complete = true,
                            error = appContext.getString(R.string.ai_reply_timeout)
                        )
                    }
                    entry.completedAt = System.currentTimeMillis()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = (e as? AiClient.AiException)?.messageFor(appContext)
                    ?: e.message
                    ?: appContext.getString(R.string.ai_error_request_failed)
                synchronized(entry) {
                    if (entry.stopRequested) return@launch
                    entry.state.value = StreamState(sb.toString(), complete = true, error = message)
                    entry.completedAt = System.currentTimeMillis()
                }
            }
            // stop/remove 已经接管（状态与落盘由它们完成），这里不能再写一次
            if (synchronized(entry) { entry.stopRequested }) return@launch
            val finished = state.value
            // 先落盘历史：超时/断流时也要保住已生成的部分；通知只是锦上添花
            saveSessionQuietly(appContext, session, finished) {
                synchronized(entry) { entry.stopRequested }
            }
            // 用户已把应用推到后台：用系统通知告诉他「回复好了」。
            // 前台完成不弹通知 —— 用户正看着流式输出，再弹是重复打扰。
            if (finished.error == null && !finished.stopped && finished.text.isNotBlank() &&
                AiReplyNotifier.isAppInBackground()
            ) {
                runCatching { AiReplyNotifier.notifyCompleted(appContext, sessionId) }
                    .onFailure { Log.w(TAG, "AI 完成通知发送失败（回复已正常落盘）", it) }
            }
            schedulePrune()
        }
        sessions[sessionId] = entry
        // 极快的回答可能在 entry 入表之前就结束了，那样协程里的 completedAt 写不到任何对象，
        // 这个 entry 就永远不会被 prune 掉。入表后补一次判定。
        if (state.value.complete) entry.completedAt = System.currentTimeMillis()
        return entry.state.asStateFlow()
    }

    /** 清理超期保留的已完成会话（释放内存）；进行中会话永不清理 */
    private fun prune() {
        val now = System.currentTimeMillis()
        sessions.entries.removeAll { (id, e) ->
            val done = e.completedAt
            done != null && (now - done) > COMPLETED_RETENTION_MS
        }
    }

    /** 查询某会话的状态流（不存在返回 null） */
    fun stateOf(sessionId: Long): StateFlow<StreamState>? = sessions[sessionId]?.state

    /** 查询某会话的元信息（进行中会话的标题/文章等；不存在返回 null） */
    fun metaOf(sessionId: Long): SessionMeta? = sessions[sessionId]?.meta

    /**
     * 已成功完成、但可能还没落盘（历史开关关闭）的会话快照。
     * 供 [com.ilyskyo.blancall.ui.viewmodel.AiViewModel.resumeSession] 从通知返回时兜底；
     * 只认「完成且无错误且有正文」的状态，进行中/失败都不算。
     */
    fun completedSnapshot(sessionId: Long): Pair<SessionMeta, StreamState>? {
        val entry = sessions[sessionId] ?: return null
        val stateValue = entry.state.value
        if (!stateValue.complete || stateValue.error != null || stateValue.text.isBlank()) return null
        return entry.meta to stateValue
    }

    /** 已注册会话的元信息（含进行中与已完成但未清理的），供历史页展示 */
    fun metaOfAll(): List<SessionMeta> = sessions.values.map { it.meta }

    /** 当前仍未完成的会话 id 列表（供历史页展示"进行中"） */
    fun activeSessions(): List<Long> =
        sessions.entries
            .filter { it.value.state.value.complete.not() }
            .map { it.key }
            .sortedDescending()

    /**
     * 用户主动停止生成：保留已生成正文并立即落盘，状态标记 [StreamState.stopped]。
     * 与 [remove] 的区别是 stop 保存、remove 不保存（会话正被删除）。
     */
    fun stop(sessionId: Long, appContext: Context) {
        val entry = sessions[sessionId] ?: return
        var stoppedState: StreamState? = null
        synchronized(entry) {
            if (entry.state.value.complete || entry.stopRequested) return
            entry.stopRequested = true
            entry.job?.cancel()
            val st = StreamState(entry.state.value.text, complete = true, stopped = true)
            entry.state.value = st
            entry.completedAt = System.currentTimeMillis()
            stoppedState = st
        }
        val st = stoppedState ?: return
        scope.launch {
            saveSessionQuietly(appContext, entry.meta, st)
            schedulePrune()
        }
    }

    /**
     * 取消并移除某会话（删除历史时调用）。
     * 必须给仍在收集状态的界面一个「已停止」的终态，否则对话页的发送态会永远卡住；
     * 同时不落盘，避免删除之后又被后台协程把文件写回来。
     */
    fun remove(sessionId: Long) {
        val entry = sessions.remove(sessionId) ?: return
        synchronized(entry) {
            entry.stopRequested = true
            entry.job?.cancel()
            if (!entry.state.value.complete) {
                entry.state.value = StreamState(
                    entry.state.value.text, complete = true, stopped = true
                )
                entry.completedAt = System.currentTimeMillis()
            }
        }
    }

    private fun cancelInternal(sessionId: Long) {
        val entry = sessions[sessionId] ?: return
        synchronized(entry) {
            entry.stopRequested = true
            entry.job?.cancel()
        }
    }

    private fun schedulePrune() {
        scope.launch {
            delay(COMPLETED_RETENTION_MS)
            prune()
        }
    }

    /**
     * 落盘一次会话。
     * @param guard 在真正写文件前再问一次「会话是否已被停止/删除」——闭掉
     *   「任务已通过前置检查、删除命令刚落地、随后又把文件写回来」的最后窗口。
     */
    private fun saveSessionQuietly(
        app: Context,
        meta: SessionMeta,
        st: StreamState?,
        guard: (() -> Boolean)? = null
    ) {
        if (!AiConfigStoreSavedPrefs.enabled(app)) return
        val state = st ?: return
        val text = state.text.takeIf { it.isNotBlank() } ?: return
        // 断流/停止也保存已生成部分，并明确标注不完整；不能把整段回答丢掉
        val finalText = if (state.error != null || state.stopped) {
            text + "\n\n" + app.getString(R.string.ai_reply_incomplete)
        } else {
            text
        }
        writeSessionFileLock(meta.sessionId) {
            if (guard?.invoke() == true) return@writeSessionFileLock
            try {
                val dir = File(app.filesDir, "ai_history").apply { mkdirs() }
                // 完整历史 = 请求时的全部 user/assistant（过滤 system）+ 本次 AI 回复
                val msgArr = JSONArray()
                meta.historyMessages.forEach { m ->
                    if (m.role == "user" || m.role == "assistant") {
                        msgArr.put(JSONObject().put("role", m.role).put("content", m.content))
                    }
                }
                msgArr.put(JSONObject().put("role", "assistant").put("content", finalText))
                val json = JSONObject().apply {
                    put("id", meta.sessionId)
                    put("title", meta.title)
                    put("createdAt", meta.sessionId)
                    put("articleIds", JSONArray().apply { meta.articleIds.forEach { put(it) } })
                    put("messages", msgArr)
                }
                val file = File(dir, "${meta.sessionId}.json")
                AtomicFiles.writeTextAtomic(file, json.toString())
                runCatching {
                    AiStoragePruner.pruneJsonDir(
                        dir,
                        AiStoragePruner.HISTORY_MAX_FILES,
                        AiStoragePruner.HISTORY_MAX_BYTES,
                        keep = file
                    )
                }
            } catch (_: Exception) { /* 保存失败不影响回答 */ }
        }
    }

    /**
     * 按 sessionId 加文件写锁：对话页 [AiViewModel] 的 saveSession 与应用级后台保存并发写同一文件时，
     * 串行化整段「检查 + 原子写」，避免后写的旧快照覆盖新快照。
     */
    fun writeSessionFileLock(sessionId: Long, block: () -> Unit) {
        val lock = fileLocks.computeIfAbsent(sessionId) { Any() }
        synchronized(lock) {
            block()
        }
    }

    private const val STREAM_TIMEOUT_MS = 120_000L
    private const val TAG = "AiStreamer"
}

/** 轻量开关读取：避免 AiStreamer 依赖 AppPrefs（ui.theme）造成循环 */
internal object AiConfigStoreSavedPrefs {
    /** 默认值与 AppPrefs 保持一致：缺省即保存（只落本机），用户显式关闭才不写盘 */
    fun enabled(app: Context): Boolean =
        app.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .getBoolean("ai_history_enabled", true)
}