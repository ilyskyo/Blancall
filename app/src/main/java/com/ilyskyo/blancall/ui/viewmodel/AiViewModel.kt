// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ilyskyo.blancall.data.ai.AiChatProfile
import com.ilyskyo.blancall.data.ai.AiClient
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.data.ai.AiContextBudget
import com.ilyskyo.blancall.data.ai.AiReplyNotifier
import com.ilyskyo.blancall.data.ai.AiStoragePruner
import com.ilyskyo.blancall.data.ai.AiStreamer
import com.ilyskyo.blancall.data.ai.SearchClient
import com.ilyskyo.blancall.data.model.Article
import com.ilyskyo.blancall.data.model.PracticeRecord
import com.ilyskyo.blancall.data.repository.ArticleRepository
import com.ilyskyo.blancall.data.repository.RecordRepository
import com.ilyskyo.blancall.ui.ai.AiHistoryMessage
import com.ilyskyo.blancall.ui.ai.deleteAiHistory
import com.ilyskyo.blancall.ui.ai.loadAiSessionData
import com.ilyskyo.blancall.ui.theme.AppPrefs
import com.ilyskyo.blancall.util.AtomicFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * AI 对话页 ViewModel：
 * - 加载选中文章，构造 system 上下文提示词
 * - 管理对话消息列表（含流式增量）
 * - 调用 AiClient 流式接口，逐段更新 UI
 */
class AiViewModel(application: Application) : AndroidViewModel(application) {

    /** 展示用消息（user / assistant / error / notice） */
    data class UiMessage(
        val id: Long,
        val role: String,          // "user" / "assistant" / "error" / "notice"
        val content: String,
        val isStreaming: Boolean = false,
        /** 错误气泡是否提供「重发」（历史缺失、主动停止这类没有可重发内容） */
        val retryable: Boolean = false,
        /** 该错误气泡对应的用户原文：重发旧气泡时不能拿「最近一次失败」顶替。 */
        val retryText: String? = null,
        /** 该错误气泡对应的用户气泡 id（重发时只移除这一轮，不误删后来的提问）。 */
        val retryUserMessageId: Long? = null,
        /** 是否写入历史：欢迎语与「已停止」提示只存在于当前界面 */
        val persist: Boolean = true
    )

    private val idCounter = AtomicLong(0)

    private val _messages = MutableStateFlow<List<UiMessage>>(emptyList())
    val messages: StateFlow<List<UiMessage>> = _messages.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    /** 上下文是否已就绪：文章加载完成前发送会拿到 0 号会话与空 system 提示 */
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    // 发送过程状态提示（如"🔍 正在联网搜索…"），null 表示无提示
    private val _statusText = MutableStateFlow<String?>(null)
    val statusText: StateFlow<String?> = _statusText.asStateFlow()

    /** 订阅 AiStreamer 增量的协程（页面退出自动取消，流本身在应用级不中断） */
    private var streamerJob: Job? = null

    /** 流代次：每次发送新消息 +1，旧订阅者据此忽略新流的状态（防止覆盖上一轮回复） */
    private var streamGeneration = 0L

    private val _title = MutableStateFlow(getApplication<Application>().getString(com.ilyskyo.blancall.R.string.ai_assistant_name))
    val title: StateFlow<String> = _title.asStateFlow()

    // 发送给 API 的完整历史（首条为 system）
    private val history = mutableListOf<AiClient.ChatMessage>()

    // system 提示依赖的文章/记录：用户中途切换配置时按新预算重建，而不是沿用进入页面时的裁切
    private var contextArticles: List<Article> = emptyList()
    private var contextRecords: List<PracticeRecord> = emptyList()

    // 当前会话持久化信息（开启「保存与 AI 的对话」时使用）
    private var sessionId: Long = 0L
    private var sessionArticleIds: List<Long> = emptyList()

    /**
     * 初始化只允许发生一次：返回历史页再回来时 ViewModel 仍存活，旧实现会在
     * LaunchedEffect 重跑时再次 initContext，把整段对话清空。
     */
    private var contextInitialized = false

    /** 当前在途的待回复气泡（停止时用于收尾） */
    private var pendingMessageId: Long? = null

    /** 用户已按停止：在途的搜索/解密协程在下一个检查点收尾，不再发起新请求 */
    @Volatile
    private var stopRequested = false

    /** 最近一次失败的 user 文本与气泡 id（供错误气泡"重发"，重发时移除旧气泡） */
    private var lastFailedUserText: String? = null
    private var lastFailedUserMessageId: Long? = null

    companion object {
        /** 搜索上下文注入前缀（N3 据此去重，只保留最新一条） */
        private const val SEARCH_CONTEXT_PREFIX = "以下是针对用户当前问题的最新网络搜索"
    }

    /** 当前配置对应的 system 提示字符预算 */
    private fun systemBudgetFor(profile: AiChatProfile?): Int {
        val tokens = AiContextBudget.effectiveTokens(profile)
        return AiContextBudget.systemPromptChars(AiContextBudget.charBudget(tokens))
    }

    /**
     * 上下文裁剪：发送给 API 的消息按"最近优先"保留到预算内，最早的轮次成对丢弃（user/assistant 对称），
     * 避免多轮对话（尤其联网搜索）后 token 超出上下文窗口导致 400 / 费用暴涨。
     * system 已按 [systemBudgetFor] 单独限长，这里只负责多轮历史的预算。
     * 不影响落盘的完整镜像 [history]。
     */
    private fun trimHistoryForRequest(full: List<AiClient.ChatMessage>, budget: Int): List<AiClient.ChatMessage> {
        if (full.size <= 1) return full

        val system = full.first()
        var remaining = budget

        // 其余消息从最近一条倒序收集，预算不足即停（丢弃最早的整轮）
        val tail = full.drop(1)
        val kept = mutableListOf<AiClient.ChatMessage>()
        for (i in tail.indices.reversed()) {
            val msg = tail[i]
            if (msg.content.length > remaining) break
            kept.add(msg)
            remaining -= msg.content.length
        }
        // 还原正序
        kept.reverse()
        // 对称保证：最旧保留的消息应以 user 开头（丢弃孤立的 assistant 开头轮次）
        while (kept.isNotEmpty() && kept.first().role != "user") {
            kept.removeAt(0)
        }

        return buildList {
            add(system)
            addAll(kept)
        }
    }

    /**
     * 初始化上下文：加载文章并构造 system 提示词（幂等，重复进入时重建）。
     */
    fun initContext(articleIds: List<Long>) {
        if (contextInitialized) return
        contextInitialized = true
        _ready.value = false
        viewModelScope.launch {
            val repo = ArticleRepository.getInstance(
                getApplication<Application>().filesDir.resolve("articles.json").absolutePath
            )
            val recordRepo = RecordRepository.getInstance(
                getApplication<Application>().filesDir.resolve("records.json").absolutePath
            )
            // 同时加载文章与练习记录（学习数据用于 AI 针对性辅导）
            val (articles, records) = withContext(Dispatchers.IO) {
                val arts = articleIds.mapNotNull { id -> runCatching { repo.getArticleById(id) }.getOrNull() }
                val recs = articleIds.flatMap { id ->
                    runCatching { recordRepo.getByArticleId(id) }.getOrNull() ?: emptyList()
                }
                arts to recs
            }
            if (articles.isEmpty()) {
                // 文章在进入页面前被删除：给出明确错误并保持发送禁用，别留一个永远空白、发不出去的对话页
                _messages.value = listOf(
                    UiMessage(
                        idCounter.incrementAndGet(), "error",
                        getApplication<Application>().getString(com.ilyskyo.blancall.R.string.ai_error_article_missing)
                    )
                )
                return@launch
            }

            _title.value = if (articles.size > 1) {
                getApplication<Application>().getString(com.ilyskyo.blancall.R.string.ai_cross_title, articles.size)
            } else {
                articles.first().title
            }
            history.clear()
            contextArticles = articles
            contextRecords = records
            val systemBudget = systemBudgetFor(AiConfigStore.activeChatProfile)
            val systemPrompt = withContext(Dispatchers.Default) {
                buildSystemPrompt(articles, records, systemBudget)
            }
            history.add(AiClient.ChatMessage("system", systemPrompt.take(systemBudget)))

            // 每次进入都是全新会话（进行中的回答会后台完成并存档，从历史页查看）
            sessionId = System.currentTimeMillis()
            sessionArticleIds = articleIds
            _messages.value = listOf(
                UiMessage(
                    id = idCounter.incrementAndGet(),
                    role = "assistant",
                    content = if (articles.size > 1) {
                        getApplication<Application>().getString(
                            com.ilyskyo.blancall.R.string.ai_welcome_multi, articles.size
                        )
                    } else {
                        getApplication<Application>().getString(
                            com.ilyskyo.blancall.R.string.ai_welcome_single, articles.first().title
                        )
                    },
                    // 欢迎语是界面引导，不属于对话内容：不写历史，避免历史页/后续上下文出现「假一轮」
                    persist = false
                )
            )
            _ready.value = true
        }
    }

    /**
     * 从历史会话恢复（继续对话）：
     * 读取保存的文章 ids 与消息，重建 system 上下文与 API 历史；
     * 会话 id 沿用原值，后续对话继续写入同一历史文件。
     */
    fun resumeSession(sessionId: Long) {
        if (contextInitialized) return
        contextInitialized = true
        _ready.value = false
        viewModelScope.launch {
            val app = getApplication<Application>()
            val restored = withContext(Dispatchers.IO) {
                loadAiSessionData(app, sessionId)
            }
            val (savedIds, savedMessages) = restored ?: run {
                // 历史开关关闭时磁盘没有这份会话，只能靠应用级内存态恢复。
                val snapshot = AiStreamer.completedSnapshot(sessionId)
                if (snapshot != null) {
                    // 已完成且成功：把最终回复并入消息列表
                    val (meta, state) = snapshot
                    val messages = meta.historyMessages
                        .filter { it.role == "user" || it.role == "assistant" }
                        .map { AiHistoryMessage(it.role, it.content) }
                        .toMutableList()
                        .apply { add(AiHistoryMessage("assistant", state.text)) }
                    meta.articleIds to messages
                } else {
                    // 仍在生成：用请求时的历史恢复，后面的实时订阅会补上流式气泡。
                    // 不处理这一支的话，历史页的「进行中」卡片在关闭保存时点进去会误报历史不存在。
                    val meta = AiStreamer.metaOf(sessionId)
                    val live = AiStreamer.stateOf(sessionId)?.value
                    if (meta == null || live == null || live.complete) {
                        _messages.value = listOf(
                            UiMessage(
                                idCounter.incrementAndGet(), "error",
                                app.getString(com.ilyskyo.blancall.R.string.ai_error_history_missing)
                            )
                        )
                        return@launch
                    }
                    meta.articleIds to meta.historyMessages
                        .filter { it.role == "user" || it.role == "assistant" }
                        .map { AiHistoryMessage(it.role, it.content) }
                }
            }

            val repo = ArticleRepository.getInstance(app.filesDir.resolve("articles.json").absolutePath)
            val recordRepo = RecordRepository.getInstance(app.filesDir.resolve("records.json").absolutePath)
            val (articles, records) = withContext(Dispatchers.IO) {
                val arts = savedIds.mapNotNull { id -> runCatching { repo.getArticleById(id) }.getOrNull() }
                val recs = savedIds.flatMap { id ->
                    runCatching { recordRepo.getByArticleId(id) }.getOrNull() ?: emptyList()
                }
                arts to recs
            }
            if (articles.isEmpty()) {
                _messages.value = listOf(UiMessage(idCounter.incrementAndGet(), "error", app.getString(com.ilyskyo.blancall.R.string.ai_error_history_articles_missing)))
                return@launch
            }

            this@AiViewModel.sessionId = sessionId
            sessionArticleIds = savedIds
            _title.value = if (articles.size > 1) {
                getApplication<Application>().getString(com.ilyskyo.blancall.R.string.ai_cross_title, articles.size)
            } else {
                articles.first().title
            }
            history.clear()
            contextArticles = articles
            contextRecords = records
            val systemBudget = systemBudgetFor(AiConfigStore.activeChatProfile)
            val systemPrompt = withContext(Dispatchers.Default) {
                buildSystemPrompt(articles, records, systemBudget)
            }
            history.add(AiClient.ChatMessage("system", systemPrompt.take(systemBudget)))
            // API 历史只含 user/assistant；error 消息仅展示不发送
            savedMessages.forEach { m ->
                if (m.role == "user" || m.role == "assistant") {
                    history.add(AiClient.ChatMessage(m.role, m.content))
                }
            }
            _messages.value = savedMessages.map { UiMessage(idCounter.incrementAndGet(), it.role, it.content) }

            // ── 进行中会话实时续订：若 AiStreamer 里该会话仍在生成，订阅增量并打标 ──
            val streamFlow = AiStreamer.stateOf(this@AiViewModel.sessionId)
            if (streamFlow != null && !streamFlow.value.complete) {
                val pendingId = idCounter.incrementAndGet()
                _messages.value = _messages.value + UiMessage(pendingId, "assistant", streamFlow.value.text, isStreaming = true)
                _title.value = _title.value + app.getString(com.ilyskyo.blancall.R.string.ai_generating_suffix)
                _isSending.value = true
                val gen = ++streamGeneration
                streamerJob = viewModelScope.launch {
                    streamFlow.collect { st ->
                        if (gen != streamGeneration) return@collect
                        updateMessage(pendingId) { it.copy(content = st.text, isStreaming = !st.complete) }
                        if (st.complete) {
                            finishStream(pendingId, st)
                        }
                    }
                }
            }
            _ready.value = true
        }
    }

    /**
     * 发送消息并流式接收回复。
     * 流式收集运行在应用级 [AiStreamer] 中：退出对话页后回答仍继续，
     * 重新进入时会恢复展示未完成的回答。
     *
     * @return 是否受理。界面据此决定要不要清空输入框——未就绪/正在发送时不能把用户刚打的字吞掉。
     */
    fun send(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _isSending.value) return false
        if (!_ready.value || sessionId <= 0L) return false

        // 回到对话页并继续操作：上一条完成通知已经没有必要挂着
        AiReplyNotifier.cancel(getApplication(), sessionId)
        // 每次新发送：清除上次失败记录（重发即新发送）
        lastFailedUserText = null
        lastFailedUserMessageId = null
        stopRequested = false

        val userMsg = UiMessage(idCounter.incrementAndGet(), "user", trimmed)
        val pendingId = idCounter.incrementAndGet()
        pendingMessageId = pendingId
        history.add(AiClient.ChatMessage("user", trimmed))
        _messages.value = _messages.value + userMsg + UiMessage(pendingId, "assistant", "", isStreaming = true)
        _isSending.value = true
        // 用户消息已入列：持久化一次
        saveSession()

        launchRequest(trimmed, pendingId, userMsg.id)
        return true
    }

    /**
     * 真正发起一轮请求。调用方负责把本轮 user 消息放进 UI 与 history；
     * regenerateLast 复用同一路径，避免「重新生成」再插入一条用户气泡。
     */
    private fun launchRequest(text: String, pendingId: Long, userMessageId: Long?) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                // 统一走 AiConfigStore 的当前生效对话配置（与练习 AI 挖空同一套配置）
                val profile = AiConfigStore.activeChatProfile
                val baseUrl = profile?.baseUrl.orEmpty().trim()
                if (baseUrl.isBlank()) {
                    throw AiClient.AiException(app.getString(com.ilyskyo.blancall.R.string.ai_error_no_url))
                }
                val model = profile?.model.orEmpty().trim()
                if (model.isBlank()) {
                    throw AiClient.AiException(app.getString(com.ilyskyo.blancall.R.string.ai_error_no_model))
                }
                // Keystore 解密放 IO 线程，避免主线程阻塞（部分设备硬件安全模块较慢）
                val apiKey = profile?.let { withContext(Dispatchers.IO) { it.decryptApiKey() } }.orEmpty()
                // 本机/模拟器上的 Ollama、LM Studio 通常无鉴权：只有远端端点才强制要 Key
                if (apiKey.isBlank() && !AiClient.isLocalEndpoint(baseUrl)) {
                    throw AiClient.AiException(app.getString(com.ilyskyo.blancall.R.string.ai_error_no_key))
                }
                if (stopRequested) {
                    finishStopped(pendingId)
                    return@launch
                }

                val charBudget = AiContextBudget.charBudget(AiContextBudget.effectiveTokens(profile))
                val systemBudget = AiContextBudget.systemPromptChars(charBudget)
                val historyBudget = AiContextBudget.historyChars(charBudget)
                // 用户可能在对话中切换了配置：按新预算重建 system 提示（文章/记录仍是最初加载的那份）
                if (contextArticles.isNotEmpty()) {
                    val rebuilt = withContext(Dispatchers.Default) {
                        buildSystemPrompt(contextArticles, contextRecords, systemBudget)
                    }
                    if (history.isNotEmpty()) {
                        history[0] = AiClient.ChatMessage("system", rebuilt.take(systemBudget))
                    }
                }

                // ── 联网搜索核验 ──
                var searchFailed: String? = null
                var searchWarning: String? = null
                if (AppPrefs.aiSearchEnabled) {
                    val searchProfile = AiConfigStore.activeSearchProfile
                    if (searchProfile == null) {
                        searchWarning = app.getString(com.ilyskyo.blancall.R.string.ai_error_search_key_missing)
                    } else {
                        val searchKey = withContext(Dispatchers.IO) { searchProfile.decryptApiKey() }
                        if (stopRequested) {
                            finishStopped(pendingId)
                            return@launch
                        }
                        // Tavily / Bearer 必须有 Key；自定义 body 认证允许无鉴权服务。
                        // DeepSeek 例外：它的搜索与对话共用同一个 Key，搜索配置留空时
                        // SearchClient 会复用当前对话配置的凭据，这里不能提前拦下来。
                        val canReuseChatKey = searchProfile.provider == "deepseek" &&
                            AiConfigStore.activeChatProfile()?.apiKeyEnc?.isNotBlank() == true
                        val needsKey = !canReuseChatKey &&
                            (searchProfile.provider == "tavily" || searchProfile.authStyle == "bearer")
                        if (needsKey && searchKey.isBlank()) {
                            searchWarning = app.getString(com.ilyskyo.blancall.R.string.ai_error_search_key_missing)
                        } else {
                            _statusText.value = app.getString(com.ilyskyo.blancall.R.string.ai_status_searching)
                            try {
                                val results = withContext(Dispatchers.IO) {
                                    // 把整个 profile 传进去：端点与认证方式按配置生效（Tavily 兼容自定义端点）
                                    SearchClient.search(searchProfile, text)
                                }
                                if (results.isNotEmpty()) {
                                    // 只保留最新一条搜索上下文，避免历史里累积过期搜索结果
                                    history.removeAll { it.role == "system" && it.content.startsWith(SEARCH_CONTEXT_PREFIX) }
                                    // 插到本轮提问之前：部分严格网关不接受「user 之后又出现 system」的顺序
                                    val ctx = AiClient.ChatMessage("system", buildSearchContext(results))
                                    val lastUser = history.indexOfLast { it.role == "user" }
                                    if (lastUser >= 0) history.add(lastUser, ctx) else history.add(ctx)
                                }
                            } catch (e: SearchClient.SearchException) {
                                searchFailed = e.messageFor(app)
                            }
                        }
                    }
                }
                if (stopRequested) {
                    finishStopped(pendingId)
                    return@launch
                }

                // 状态行前面已经有三个呼吸圆点，这里不再挂 emoji / 符号前缀
                val answering = app.getString(com.ilyskyo.blancall.R.string.ai_answering)
                _statusText.value = when {
                    searchFailed != null -> app.getString(
                        com.ilyskyo.blancall.R.string.ai_status_search_failed, searchFailed.orEmpty()
                    )
                    // 别让「未配置搜索 Key」被随后覆盖成「回答中」——用户会以为搜索真的跑了
                    searchWarning != null -> "$searchWarning · $answering"
                    else -> answering
                }

                // 启动本会话的应用级流式回答（页面销毁后依然继续，结束自动落盘历史）
                val sessionIdNow = sessionId
                val gen = ++streamGeneration
                val historySnapshot = history.toList()
                // 发送给 API 的历史做上下文裁剪（多轮后 token 不超限）；落盘仍用完整镜像
                val requestMessages = trimHistoryForRequest(historySnapshot, historyBudget)
                val streamFlow = AiStreamer.start(
                    sessionIdNow,
                    app,
                    baseUrl,
                    apiKey,
                    model,
                    requestMessages,
                    AiStreamer.SessionMeta(
                        sessionIdNow,
                        sessionArticleIds,
                        _title.value,
                        text,
                        historySnapshot
                    )
                )
                // 停止刚好发生在「最后一次检查」与 start 之间：流已经建好，立即按停止处理
                if (stopRequested) AiStreamer.stop(sessionIdNow, app)
                observeAiStream(pendingId, gen, streamFlow)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 协程取消（如退出页面）必须向上传播，不能当作业务错误处理
                throw e
            } catch (e: Exception) {
                if (stopRequested) {
                    finishStopped(pendingId)
                    return@launch
                }
                // 移除已加入历史但未获回复的用户消息，避免重发时重复；记录文本供"重发"
                if (history.isNotEmpty() && history.last().role == "user") {
                    lastFailedUserText = history.last().content
                    history.removeAt(history.lastIndex)
                }
                lastFailedUserMessageId = userMessageId
                replaceMessage(
                    pendingId,
                    UiMessage(
                        pendingId, "error",
                        (e as? AiClient.AiException)?.messageFor(app)
                            ?: e.message
                            ?: app.getString(com.ilyskyo.blancall.R.string.ai_error_request_failed),
                        retryable = true,
                        retryText = lastFailedUserText ?: text,
                        retryUserMessageId = userMessageId,
                    )
                )
                _isSending.value = false
                _statusText.value = null
                pendingMessageId = null
                saveSession()
            }
        }
    }

    /**
     * 重新生成某一条回答（不新增用户气泡）。
     *
     * 语义与聊天客户端一致：这条回答及其之后的所有内容都作废，用原来的提问重新请求一次 ——
     * 所以它既能重答最后一条，也能重答中间某一条（后面的对话随之被丢弃）。
     *
     * @return 是否受理
     */
    fun regenerateFrom(assistantMessageId: Long): Boolean {
        if (_isSending.value || !_ready.value) return false
        val list = _messages.value
        val idx = list.indexOfFirst { it.id == assistantMessageId }
        if (idx < 0) return false
        // 该回答对应的提问 = 它之前最近的一条用户消息
        val userIndex = precedingUserTurn(list.map { it.role }, idx) ?: return false
        val userText = list[userIndex].content
        if (userText.isBlank()) return false

        AiReplyNotifier.cancel(getApplication(), sessionId)
        val keep = list.subList(0, userIndex + 1).toList()
        _messages.value = keep
        rebuildHistory(keep)
        val pendingId = idCounter.incrementAndGet()
        _messages.value = _messages.value + UiMessage(pendingId, "assistant", "", isStreaming = true)
        lastFailedUserText = null
        lastFailedUserMessageId = null
        stopRequested = false
        pendingMessageId = pendingId
        _isSending.value = true
        saveSession()
        launchRequest(userText, pendingId, list[userIndex].id)
        return true
    }

    /**
     * 修改某条用户消息后重新提问：该消息之后的内容全部作废，用新文本作为这一轮重新发送。
     * 界面上的气泡 id 不变语义（旧的那条被替换为新气泡），API 历史同步截断。
     *
     * @return 是否受理（文本为空 / 正在生成 / 未就绪时不受理）
     */
    fun editMessage(userMessageId: Long, newText: String): Boolean {
        val trimmed = newText.trim()
        if (trimmed.isEmpty() || _isSending.value || !_ready.value || sessionId <= 0L) return false
        val list = _messages.value
        val idx = list.indexOfFirst { it.id == userMessageId && it.role == "user" }
        if (idx < 0) return false

        AiReplyNotifier.cancel(getApplication(), sessionId)
        // 保留这条消息之前的内容，把它本身和后面对话一起丢掉：编辑即从这一点重新分叉
        val keep = list.subList(0, idx).toList()
        _messages.value = keep
        rebuildHistory(keep)
        lastFailedUserText = null
        lastFailedUserMessageId = null
        stopRequested = false
        // 交给 send：它会重新入列用户气泡并发起请求
        return send(trimmed)
    }

    /**
     * 按界面可见消息重建 API 历史：system（文章上下文）打头，其余按 user/assistant 顺序重放。
     *
     * 用于「编辑 / 重新生成」截断之后 —— 直接对 [history] 做删除很容易漏掉
     * 搜索注入的 system 片段或残留的半轮，重建比修补更不容易错。
     */
    private fun rebuildHistory(visible: List<UiMessage>) {
        val system = history.firstOrNull {
            it.role == "system" && !it.content.startsWith(SEARCH_CONTEXT_PREFIX)
        }
        history.clear()
        if (system != null) history.add(system)
        visible.forEach { m ->
            if ((m.role == "user" || m.role == "assistant") && m.persist && m.content.isNotBlank()) {
                history.add(AiClient.ChatMessage(m.role, m.content))
            }
        }
    }

    /** 用户按下停止：流已建立时交给 AiStreamer 收尾；还在搜索/解密时打标，等检查点收尾。 */
    fun stop() {
        if (!_isSending.value) return
        stopRequested = true
        val app = getApplication<Application>()
        if (AiStreamer.stateOf(sessionId) != null) {
            AiStreamer.stop(sessionId, app)
        } else {
            // 请求尚未真正发出：告诉用户正在收尾，等 send 协程在下一个 await 之后落终态
            _statusText.value = app.getString(com.ilyskyo.blancall.R.string.ai_stopping)
        }
    }

    /** 在「请求尚未发出」阶段停止：不落盘，保留用户消息，只把空气泡换成中性提示。 */
    private fun finishStopped(pendingId: Long) {
        if (pendingMessageId != pendingId) return
        val app = getApplication<Application>()
        replaceMessage(pendingId, UiMessage(pendingId, "notice", app.getString(com.ilyskyo.blancall.R.string.ai_stopped)))
        _title.value = _title.value.removeSuffix(app.getString(com.ilyskyo.blancall.R.string.ai_generating_suffix))
        _isSending.value = false
        _statusText.value = null
        pendingMessageId = null
        lastFailedUserText = null
        lastFailedUserMessageId = null
    }

    /** 订阅本会话的流式回答：把增量推到界面；完成/出错后收尾并停止订阅。 */
    private fun observeAiStream(
        pendingId: Long,
        gen: Long,
        flow: kotlinx.coroutines.flow.StateFlow<AiStreamer.StreamState>
    ) {
        streamerJob?.cancel()
        streamerJob = viewModelScope.launch {
            flow.collect { st ->
                // 新消息已发出（代次变化）：本订阅属于旧轮，忽略其状态，绝不覆盖上轮回复
                if (gen != streamGeneration) return@collect
                updateMessage(pendingId) { it.copy(content = st.text, isStreaming = !st.complete) }
                if (st.complete) {
                    finishStream(pendingId, st)
                }
            }
        }
    }

    /** 流结束统一收尾：去标题"（生成中…）"后缀、落盘、结束发送态并停止订阅。 */
    private fun finishStream(pendingId: Long, st: AiStreamer.StreamState) {
        val app = getApplication<Application>()
        _title.value = _title.value.removeSuffix(app.getString(com.ilyskyo.blancall.R.string.ai_generating_suffix))
        when {
            // 已生成正文后断流/超时/停止：保留正文并标注不完整，绝不整段丢掉
            st.text.isNotBlank() && (st.error != null || st.stopped) -> {
                history.add(AiClient.ChatMessage("assistant", st.text))
                val display = st.text + "\n\n" + app.getString(com.ilyskyo.blancall.R.string.ai_reply_incomplete)
                updateMessage(pendingId) { it.copy(content = display, isStreaming = false) }
                lastFailedUserText = null
                lastFailedUserMessageId = null
                // 主动停止由 AiStreamer 落盘；网络错误在本层落盘（同样带不完整标记）
                if (!st.stopped) saveSession()
            }
            // 一个字都没生成：网络错误移除用户消息以支持重发；
            // 主动停止则保留这轮提问（用户没有要求撤回），只给中性提示，不提供重发。
            st.error != null || st.stopped -> {
                val failedUser = lastUserMessageBefore(pendingId)
                if (!st.stopped) {
                    if (history.isNotEmpty() && history.last().role == "user") {
                        lastFailedUserText = history.last().content
                        history.removeAt(history.lastIndex)
                    }
                    lastFailedUserMessageId = failedUser?.id
                }
                val content = if (st.stopped) app.getString(com.ilyskyo.blancall.R.string.ai_stopped)
                else st.error.orEmpty()
                replaceMessage(
                    pendingId,
                    UiMessage(
                        pendingId,
                        if (st.stopped) "notice" else "error",
                        content,
                        retryable = !st.stopped
                    )
                )
                if (!st.stopped) saveSession()
            }
            else -> {
                history.add(AiClient.ChatMessage("assistant", st.text))
                updateMessage(pendingId) { it.copy(content = st.text, isStreaming = false) }
                lastFailedUserText = null
                lastFailedUserMessageId = null
                saveSession()
            }
        }
        _isSending.value = false
        _statusText.value = null
        pendingMessageId = null
        // 本轮完成：停止订阅（防止误覆盖已完成回复）
        streamerJob?.cancel()
    }

    /** 找到待回复气泡之前最近的一条用户消息（重发时要把旧气泡一起移除） */
    private fun lastUserMessageBefore(pendingId: Long): UiMessage? {
        val list = _messages.value
        val idx = list.indexOfFirst { it.id == pendingId }
        if (idx <= 0) return null
        return list.subList(0, idx).lastOrNull { it.role == "user" }
    }

    /** 重发某条错误气泡对应的提问（错误气泡"重发"按钮调用）。 */
    fun retryLast(errorMessageId: Long? = null) {
        val error = errorMessageId?.let { id -> _messages.value.firstOrNull { it.id == id && it.role == "error" } }
        // 旧实现只认全局 lastFailedUserText：点旧错误气泡会把「最新一条提问」重发出去，
        // 还会移除最新那条用户气泡。这里优先用错误气泡自带的文本/气泡 id。
        val text = error?.retryText ?: lastFailedUserText ?: return
        if (_isSending.value || !_ready.value) return
        val removeIds = buildSet {
            errorMessageId?.let(::add)
            (error?.retryUserMessageId ?: lastFailedUserMessageId)?.let(::add)
        }
        if (removeIds.isNotEmpty()) {
            _messages.value = _messages.value.filterNot { it.id in removeIds }
        }
        lastFailedUserText = null
        lastFailedUserMessageId = null
        // 直接复用 send：内部会清空失败记录并重新入列
        send(text)
    }

    /** 更新指定 id 的消息（流式增量）：定位下标后就地替换，避免每次全量重建 */
    private fun updateMessage(id: Long, transform: (UiMessage) -> UiMessage) {
        val list = _messages.value
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        _messages.value = list.toMutableList().also { it[idx] = transform(it[idx]) }
    }

    /** 替换指定 id 的消息（错误态）：定位下标后就地替换，避免每次全量重建 */
    private fun replaceMessage(id: Long, newMsg: UiMessage) {
        val list = _messages.value
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        _messages.value = list.toMutableList().also { it[idx] = newMsg }
    }

    /**
     * 构建搜索结果注入文本：供 AI 优先参考核验（标注来源）。
     */
    private fun buildSearchContext(results: List<SearchClient.SearchResult>): String {
        val sb = StringBuilder("$SEARCH_CONTEXT_PREFIX 结果（请优先参考核验，并标注来源）：\n")
        results.take(5).forEachIndexed { i, r ->
            sb.append("${i + 1}. ").append(r.title).append("\n")
            sb.append(r.content.take(500)).append("\n")
            if (r.url.isNotBlank()) sb.append("来源：").append(r.url).append("\n")
            sb.append("\n")
        }
        return sb.toString()
    }

    /**
     * 持久化当前会话到 filesDir/ai_history/<sessionId>.json。
     * 仅在开启「保存与 AI 的对话」时生效；流式过程中不调用（避免频繁 IO），
     * 只在用户消息入列 / 回复完成 / 出错三个节点保存。
     */
    private fun saveSession() {
        if (!AppPrefs.aiHistoryEnabled) return
        if (sessionId <= 0L) return
        val title = _title.value
        // 与 AiStreamer 落盘一致：只持久化 user/assistant（error/notice 与欢迎语仅展示）
        val msgs = _messages.value.filter {
            it.persist && it.content.isNotBlank() && (it.role == "user" || it.role == "assistant")
        }
        if (msgs.isEmpty()) {
            // 「编辑上一条」可能把会话撤空：删掉文件，别在历史里留一条空会话
            viewModelScope.launch { deleteAiHistory(getApplication(), sessionId) }
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                AiStreamer.writeSessionFileLock(sessionId) {
                    try {
                        val dir = File(getApplication<Application>().filesDir, "ai_history").apply { mkdirs() }
                        val json = JSONObject().apply {
                            put("id", sessionId)
                            put("title", title)
                            put("createdAt", sessionId)
                            put("articleIds", JSONArray().apply { sessionArticleIds.forEach { put(it) } })
                            put("messages", JSONArray().apply {
                                msgs.forEach { m ->
                                    put(JSONObject().put("role", m.role).put("content", m.content))
                                }
                            })
                        }
                        val file = File(dir, "$sessionId.json")
                        AtomicFiles.writeTextAtomic(file, json.toString())
                        runCatching {
                            AiStoragePruner.pruneJsonDir(
                                dir,
                                AiStoragePruner.HISTORY_MAX_FILES,
                                AiStoragePruner.HISTORY_MAX_BYTES,
                                keep = file
                            )
                        }
                    } catch (_: Exception) { /* 保存失败不影响对话 */ }
                }
            }
        }
    }

    /**
     * 构造 system 提示词：注入文章全文作为上下文（多篇时标注来源，按 model 预算截断），
     * 并附上用户学习数据（练习次数 / 正确率 / 错误分布 / 高频易错内容），供 AI 针对性辅导。
     */
    private fun buildSystemPrompt(
        articles: List<Article>,
        records: List<PracticeRecord>,
        systemBudget: Int
    ): String {
        // 文章占 system 预算的 4/5，剩余留给学习数据；语言要求放最前面，防止尾部被截时丢掉
        val articleBudget = (systemBudget * 4 / 5 / articles.size.coerceAtLeast(1)).coerceAtLeast(500)
        val sb = StringBuilder(
            "你是 Blancall 学习助手（直接自称\"Blancall 学习助手\"即可，不要自称或解释为\"完形填空\"）。" +
                "请用与用户提问相同的语言回答。\n" +
                "用户正在学习以下文章内容，请基于这些内容回答问题（可以解释难点、出练习题、总结要点等）：\n"
        )
        articles.forEach { a ->
            sb.append("【").append(a.title).append("】\n")
            sb.append(a.content.take(articleBudget))
            sb.append("\n\n")
        }
        // 学习数据接入（无记录时跳过）
        buildStudyDataSummary(records)?.let { sb.append(it) }
        return sb.toString()
    }

    /**
     * 构建学习数据摘要（无练习记录时返回 null）：
     * 练习次数 / 模式分布 / 总体正确率 / 错误类型分布 / 高频易错内容。
     */
    private fun buildStudyDataSummary(records: List<PracticeRecord>): String? {
        if (records.isEmpty()) return null
        val sb = StringBuilder()
        sb.append("\n【用户学习数据】\n")
        sb.append("练习次数：").append(records.size).append(" 次\n")

        val modes = records.groupBy { it.mode }
        if (modes.isNotEmpty()) {
            sb.append("练习模式：")
            sb.append(modes.entries.joinToString("、") { (m, list) ->
                when (m) {
                    "SENTENCE" -> "句子挖空 ${list.size}次"
                    "WORD" -> "字词挖空 ${list.size}次"
                    "REVERSE" -> "反向默写 ${list.size}次"
                    else -> "其他 ${list.size}次"
                }
            })
            sb.append("\n")
        }

        val totalBlanks = records.sumOf { it.totalBlanks }
        val totalCorrect = records.sumOf { it.correctCount }
        if (totalBlanks > 0) {
            sb.append("总体正确率：").append(totalCorrect * 100 / totalBlanks).append("%\n")
        }

        val mistakes = records.flatMap { it.mistakes }
        if (mistakes.isNotEmpty()) {
            val typo = mistakes.count { it.errorType == "TYPO" }
            val missing = mistakes.count { it.errorType == "MISSING" }
            val extra = mistakes.count { it.errorType == "EXTRA" }
            val order = mistakes.count { it.errorType == "WRONG_ORDER" }
            val incorrect = mistakes.count { it.errorType == "INCORRECT" }
            sb.append("错误类型分布：")
            val parts = mutableListOf<String>()
            if (typo > 0) parts.add("记错 $typo")
            if (missing > 0) parts.add("漏字 $missing")
            if (extra > 0) parts.add("多字 $extra")
            if (order > 0) parts.add("顺序错 $order")
            if (incorrect > 0) parts.add("不正确 $incorrect")
            sb.append(parts.joinToString("、")).append("\n")

            // 高频易错内容（取前 8 个，长文本截断防 token 浪费）
            val topErrors = mistakes.map { it.correctAnswer }
                .filter { it.isNotBlank() }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(8)
            if (topErrors.isNotEmpty()) {
                sb.append("高频易错内容：")
                sb.append(topErrors.joinToString("、") { "${it.key.take(20)}（错${it.value}次）" })
                sb.append("\n")
            }
        }
        sb.append("请结合以上学习数据针对性辅导：如针对易错内容出练习题、分析错误原因、给出复习建议。")
        return sb.toString()
    }
}

/**
 * 找下标 [from] 之前最近的一条 user 消息 —— 「重新生成某条回答」靠它定位这条回答对应的提问。
 *
 * 抽成纯函数是为了能单测：历史残缺（助手气泡打头）时必须返回 null，
 * 而不是把更早的某个提问当成它的提问去重发。
 */
internal fun precedingUserTurn(roles: List<String>, from: Int): Int? {
    // from 是「某条消息的下标」，只看它之前的部分；from == size 当作「末尾之后」
    if (from <= 0 || from > roles.size) return null
    for (i in (from - 1) downTo 0) {
        if (roles[i] == "user") return i
    }
    return null
}
