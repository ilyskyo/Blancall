// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.viewmodel

import android.app.Application
import com.ilyskyo.blancall.algorithm.AnswerChecker
import com.ilyskyo.blancall.algorithm.AiClozeGenerator
import com.ilyskyo.blancall.algorithm.AiEquivalenceJudge
import com.ilyskyo.blancall.algorithm.BlancallGenerator
import com.ilyskyo.blancall.data.ai.AiClient
import com.ilyskyo.blancall.data.ai.AiChatProfile
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.data.ai.AiStoragePruner
import com.ilyskyo.blancall.data.model.Article
import com.ilyskyo.blancall.ui.theme.AppPrefs
import com.ilyskyo.blancall.util.AtomicFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * AI 控制器（仅 Pro 版）：承载「难度采集 / 训练分析」相关的状态与逻辑，
 * 从 [PracticeViewModel] 抽离而成，行为与原实现保持一致。
 *
 * 设计要点（保障「行为零变化」）：
 * - 所有 AI 状态（难度采集页、生成中/进度/错误、训练分析）的私有 backing flow 仍保留为
 *   `internal`，仅供同包的 [PracticeViewModel] 在 `regenerateCurrentModeViaAi` / `reset`
 *   等无法搬离 VM 的生成/清理路径中直接写入；UI 只通过同名只读 `StateFlow` 读取。
 * - 需要读取/触发 VM 侧状态的地方，一律通过构造时注入的 lambda 回调完成，
 *   不持有 VM 引用、不反向依赖 VM 的生成逻辑。
 * - `regenerateCurrentModeViaAi` / `generateDictationLocal` 及其对挖空结果、段落、答案状态的
 *   写入与保存流程深度耦合，按解耦准则保留在 VM 中，本控制器只通过回调触发它们。
 */

/** AI 挖空生成总超时（毫秒）：超时自动回退本地算法，避免"一直加载" */
internal const val AI_GENERATE_TIMEOUT_MS = 40_000L

/** 等价复核超时：小请求给 20s 即可；超时按「无意见」处理，不阻塞分析主流程 */
internal const val AI_EQUIVALENCE_TIMEOUT_MS = 20_000L

/**
 * 挖空生成的「无进展」判定：连续这么久没有任何新字符，就认为这一轮已经卡死。
 * 上面那个 40s 总超时对阻塞式网络读是拦不住的（取消传不进 socket 读），
 * 所以真正负责收场的是看门狗（见 PracticeViewModel.startAiStallWatchdog）。
 */
internal const val AI_STALL_TIMEOUT_MS = 60_000L

/** 看门狗轮询间隔 */
internal const val AI_STALL_POLL_MS = 3_000L

class PracticeAiController(
    private val scope: CoroutineScope,
    private val appContext: Application,
    private val getArticle: () -> Article?,
    private val getMode: () -> BlancallMode,
    private val getCheckResults: () -> Map<Int, AnswerChecker.CheckDetail>,
    private val getDictationCheckResult: () -> AnswerChecker.DictationCheckResult?,
    private val getWeakHintCount: () -> Int,
    private val getStrongHintCount: () -> Int,
    private val getSectionMode: () -> SectionMode,
    private val getSelectedSections: () -> Set<Int>,
    private val setStrategy: (BlancallGenerator.Strategy) -> Unit,
    private val setSectionMode: (SectionMode) -> Unit,
    private val setSelectedSections: (Set<Int>) -> Unit,
    private val regenerateCurrentModeViaAi: () -> Unit,
    private val regenerateCloze: () -> Unit,
    private val generateDictationLocal: () -> Unit,
    private val onDifficultyCollectionCancelled: () -> Unit
) {

    // ── AI 挖空（Pro 版）状态 ──

    /** 是否显示难度信息采集页（AI 开启且尚未指定难度时） */
    internal val _showDifficultyInfo = MutableStateFlow(false)
    val showDifficultyInfo: StateFlow<Boolean> = _showDifficultyInfo.asStateFlow()

    /** 已确认的难度档位（难/中等/合适），模式切换时沿用 */
    internal val _difficulty = MutableStateFlow("合适")
    val difficulty: StateFlow<String> = _difficulty.asStateFlow()

    /** 已确认的自定义需求，作为 AI 的可选范围/空数提示 */
    internal val _customRequest = MutableStateFlow("")
    val customRequest: StateFlow<String> = _customRequest.asStateFlow()

    /** AI 生成中（显示挖空生成加载页） */
    internal val _isAiGenerating = MutableStateFlow(false)
    val isAiGenerating: StateFlow<Boolean> = _isAiGenerating.asStateFlow()

    /** AI 挖空已接收的内容字符数（用于生成页进度反馈，数字递增表明 AI 正在生成） */
    internal val _aiProgress = MutableStateFlow(0)
    val aiProgress: StateFlow<Int> = _aiProgress.asStateFlow()

    /** AI 生成错误提示（失败时回退本地算法，仍可练习） */
    internal val _aiError = MutableStateFlow<String?>(null)
    val aiError: StateFlow<String?> = _aiError.asStateFlow()

    internal var aiGenerateJob: Job? = null

    /**
     * 本轮挖空生成的序号。每次发起新生成、用户取消、看门狗中止都会推进它。
     *
     * 存在的理由：`aiGenerateJob.cancel()` 是"打断"，但被取消的协程可能在几秒后才真正停下
     * （网络读是阻塞式，取消传不进去），而它在收尾时会把 `_isAiGenerating` 之类的状态再写一遍。
     * 只让**当前序号**的那一轮有权改状态，旧的一轮即使醒了也只能退出、不许碰 UI。
     */
    internal var aiGenerationSeq: Int = 0

    /** 无进展看门狗：网络层卡死时保证加载页能收起来（见 PracticeViewModel） */
    internal var aiWatchdogJob: Job? = null

    /** 开启新一轮生成，返回本轮序号 */
    internal fun beginAiGeneration(): Int = ++aiGenerationSeq

    /** 作废当前轮次（取消 / 中止 / 已被新一轮取代） */
    internal fun invalidateAiGeneration() {
        aiGenerationSeq++
        aiWatchdogJob?.cancel()
        aiWatchdogJob = null
    }

    /** 该轮是否仍是当前轮：只有当前轮允许改生成相关的 UI 状态 */
    internal fun isCurrentAiGeneration(token: Int): Boolean = token == aiGenerationSeq

    /** 是否已确认过难度（确认后不再重复弹出；模式切换沿用难度直接生成） */
    internal var difficultyConfirmed = false

    /** 用户选择「使用本地算法」后置为 true：后续切模式一律走本地算法，不再用 AI 生成 */
    internal var useLocalCloze = false

    // ── 训练分析（Pro）状态 ──

    internal val _trainingAnalysis = MutableStateFlow<String?>(null)
    /** 本次训练分析（Markdown 文本）；null=尚未生成 */
    val trainingAnalysis: StateFlow<String?> = _trainingAnalysis.asStateFlow()

    internal val _analysisLoading = MutableStateFlow(false)
    val analysisLoading: StateFlow<Boolean> = _analysisLoading.asStateFlow()

    internal val _analysisError = MutableStateFlow(false)
    val analysisError: StateFlow<Boolean> = _analysisError.asStateFlow()

    internal var analysisJob: Job? = null

    // ── 难度采集页统一入口 ──

    /** AI 已开启且未确认难度时弹出采集页（幂等，重复调用无副作用） */
    internal fun maybeCollectDifficultyIfNeeded() {
        if (isAiAvailable() && !difficultyConfirmed && !_showDifficultyInfo.value) {
            _showDifficultyInfo.value = true
            _aiError.value = null
            _isAiGenerating.value = false
        }
    }

    private fun hasAiProfile(): Boolean {
        val profile = AiConfigStore.activeChatProfile ?: return false
        // 本机/模拟器端点允许无 Key（Ollama / LM Studio）
        return profile.baseUrl.isNotBlank() &&
            (profile.apiKeyEnc.isNotBlank() || AiClient.isLocalEndpoint(profile.baseUrl))
    }

    /** AI 引擎是否可用（设置里开启 AI 且已配置有效对话连接） */
    fun isAiAvailable(): Boolean = AppPrefs.aiEnabled && hasAiProfile()

    /** 挖空是否走 AI：AI 引擎可用且开启「使用AI挖空」。关闭时挖空用本地算法，但采集页仍会弹出。 */
    fun isAiClozeEnabled(): Boolean = isAiAvailable() && AppPrefs.useAiCloze

    /** 难度采集页确认：记录难度、挖空策略与自定义需求，并按 AI 生成当前模式挖空。 */
    fun confirmDifficultyAndGenerate(
        difficultyLabel: String,
        custom: String,
        strategy: BlancallGenerator.Strategy
    ) {
        _difficulty.value = AiClozeGenerator.normalizeDifficulty(difficultyLabel)
        _customRequest.value = custom.trim()
        setStrategy(strategy)
        difficultyConfirmed = true
        useLocalCloze = false  // 用户确认 AI 难度 → 走 AI 生成
        _showDifficultyInfo.value = false
        regenerateCurrentModeViaAi()
    }

    /** 取消难度采集：回到进入采集页之前的地方（模式选择浮层重新出现）。 */
    fun cancelDifficultyCollection() {
        _showDifficultyInfo.value = false
        _isAiGenerating.value = false
        _aiError.value = null
        // 清理当前模式的半成品（VM 侧挖空/答案状态），回到"未选模式"状态（Screen 侧恢复模式选择浮层）
        onDifficultyCollectionCancelled()
    }

    /** 采集页"跳过 AI，用本地算法生成"：不采集难度，直接本地挖空。 */
    fun skipAiAndGenerateLocal() {
        _showDifficultyInfo.value = false
        _isAiGenerating.value = false
        _aiError.value = null
        // 用户选择「使用本地算法」：确认无需 AI 难度采集，后续切换模式不再弹采集页、一律走本地
        difficultyConfirmed = true
        useLocalCloze = true
        if (getMode() == BlancallMode.REVERSE) generateDictationLocal() else regenerateCloze()
    }

    /** 本地采集页确认（「使用AI挖空」关闭时）：记录挖空策略与段落选择，按本地算法生成当前模式挖空。 */
    fun confirmLocalClozeSettings(
        strategy: BlancallGenerator.Strategy,
        sectionMode: SectionMode,
        selected: Set<Int>
    ) {
        setStrategy(strategy)
        setSectionMode(sectionMode)
        setSelectedSections(selected)
        difficultyConfirmed = true
        useLocalCloze = true  // 本地确认 → 后续一律走本地算法
        _showDifficultyInfo.value = false
        _isAiGenerating.value = false
        _aiError.value = null
        if (getMode() == BlancallMode.REVERSE) generateDictationLocal() else regenerateCloze()
    }

    /** 取消当前 AI 生成并回退本地算法（生成页"本地生成"按钮）。 */
    fun cancelAiGeneration() {
        // 先作废轮次：被取消的协程醒来后不许再把加载页点亮/覆盖回生成中
        invalidateAiGeneration()
        aiGenerateJob?.cancel()
        _isAiGenerating.value = false
        _aiError.value = null
        if (getMode() == BlancallMode.REVERSE) generateDictationLocal() else regenerateCloze()
    }

    // ── 训练分析（Pro）：提交判分后由 AI 生成"本次训练分析"（Markdown） ──

    /**
     * 提交判分后调用：AI 可用且「AI 训练分析」开关开启时生成训练分析（失败可手动重试）。
     * 与挖空来源无关 —— 本地挖空生成的练习同样会走到这里。
     */
    fun generateTrainingAnalysis() {
        if (!AppPrefs.aiAnalysisEnabled) return
        if (!isAiAvailable()) return
        if (_analysisLoading.value) return
        analysisJob?.cancel()
        _analysisLoading.value = true
        _analysisError.value = false
        // 必须持有 Job：clearAnalysisState/换文章时才能真的取消，否则迟到结果会写进下一轮训练
        analysisJob = scope.launch {
            val profile = AiConfigStore.activeChatProfile
            if (profile == null) {
                _analysisLoading.value = false
                _analysisError.value = true
                return@launch
            }
            // B3-5：可选旁路 —— 先把同义表达复核一遍，结论并入分析输入（不参与判分）
            val equivalenceNotes = if (AppPrefs.aiEquivalenceReview) {
                buildEquivalenceNotes(profile)
            } else {
                ""
            }
            val messages = listOf(
                AiClient.ChatMessage("system", AiClozeGenerator.buildAnalysisSystemPrompt()),
                AiClient.ChatMessage(
                    "user",
                    AiClozeGenerator.buildAnalysisRequest(
                        title = getArticle()?.title.orEmpty(),
                        modeLabel = when (getMode()) {
                            BlancallMode.SENTENCE -> appContext.getString(com.ilyskyo.blancall.R.string.cloze_mode_sentence)
                            BlancallMode.WORD -> appContext.getString(com.ilyskyo.blancall.R.string.cloze_mode_word)
                            BlancallMode.REVERSE -> appContext.getString(com.ilyskyo.blancall.R.string.cloze_mode_reverse)
                        },
                        scoreLine = buildAnalysisScoreLine(),
                        mistakeSummary = buildAnalysisMistakeSummary() +
                            if (equivalenceNotes.isBlank()) "" else "\n" + equivalenceNotes,
                        weakHints = getWeakHintCount(),
                        strongHints = getStrongHintCount()
                    )
                )
            )
            val sb = StringBuilder()
            try {
                val apiKey = withContext(Dispatchers.IO) { profile.decryptApiKey() }
                val completed = withTimeoutOrNull(AI_GENERATE_TIMEOUT_MS) {
                    AiClient.streamChat(profile.baseUrl, apiKey, profile.model, messages)
                        .collect { sb.append(it) }
                    true
                } ?: false
                if (!completed || sb.isEmpty()) throw AiClient.AiException(appContext.getString(com.ilyskyo.blancall.R.string.ai_error_analysis_timeout))
                val text = sb.toString().trim()
                _trainingAnalysis.value = text
                // 持久化训练分析：退出批改页后仍可在「AI 历史」/学习数据中查看
                persistTrainingAnalysis(text)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _trainingAnalysis.value = null
                _analysisError.value = true
            } finally {
                _analysisLoading.value = false
            }
        }
    }

    /**
     * B3-5：AI 等价复核。对本地判错且用户写了内容的空，让模型判断是否同义；
     * 结果作为「AI 语义复核：…」若干行并入训练分析的输入 —— 判分/分数/复习量都不变。
     * 未配置 / 超时 / 解析为空 → 返回空串，分析完全退化为原行为。
     */
    private suspend fun buildEquivalenceNotes(profile: AiChatProfile): String {
        val candidates = getCheckResults().entries
            .filter { it.value.result != AnswerChecker.Result.CORRECT && it.value.userAnswer.isNotBlank() }
            .take(AiEquivalenceJudge.MAX_CANDIDATES)
            .map { (idx, detail) ->
                AiEquivalenceJudge.Candidate(
                    index = idx,
                    expected = detail.correctAnswer,
                    written = detail.userAnswer,
                )
            }
        if (candidates.isEmpty()) return ""
        val messages = listOf(
            AiClient.ChatMessage("system", AiEquivalenceJudge.buildSystemPrompt()),
            AiClient.ChatMessage("user", AiEquivalenceJudge.buildRequest(candidates)),
        )
        val sb = StringBuilder()
        val completed = try {
            val apiKey = withContext(Dispatchers.IO) { profile.decryptApiKey() }
            withTimeoutOrNull(AI_EQUIVALENCE_TIMEOUT_MS) {
                AiClient.streamChat(profile.baseUrl, apiKey, profile.model, messages)
                    .collect { sb.append(it) }
                true
            } ?: false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return ""
        }
        if (!completed) return ""
        val verdicts = AiEquivalenceJudge.decode(sb.toString(), candidates.map { it.index }.toSet())
        if (verdicts.isEmpty()) return ""
        return verdicts.joinToString("\n") { AiEquivalenceJudge.toPromptLine(it) }
    }

    /** 把训练分析写入 ai_analysis/<timestamp>.json */
    private fun persistTrainingAnalysis(text: String) {
        try {
            val dir = File(appContext.filesDir, "ai_analysis").apply { mkdirs() }
            val createdAt = System.currentTimeMillis()
            val stats = analysisStats()
            val json = org.json.JSONObject().apply {
                put("createdAt", createdAt)
                put("articleId", getArticle()?.id ?: 0L)
                put("articleTitle", getArticle()?.title.orEmpty())
                put("modeLabel", when (getMode()) {
                    BlancallMode.SENTENCE -> appContext.getString(com.ilyskyo.blancall.R.string.cloze_mode_sentence)
                    BlancallMode.WORD -> appContext.getString(com.ilyskyo.blancall.R.string.cloze_mode_word)
                    BlancallMode.REVERSE -> appContext.getString(com.ilyskyo.blancall.R.string.cloze_mode_reverse)
                })
                // 详情页要用它决定第二格成绩的语义（反向默写是综合得分，其余是平均相似度）
                put("modeKey", getMode().name)
                put("weakHints", getWeakHintCount())
                put("strongHints", getStrongHintCount())
                // 成绩结构化落盘：详情页顶部要把它画成一组大数字。
                // 早期只存了正文，回看时只能从 Markdown 里正则抠，抠不到就完全没有成绩。
                put("clozeTotal", stats.total)
                put("clozeCorrect", stats.correct)
                put("scorePercent", stats.percent)
                put("analysis", text)
            }
            val file = File(dir, "$createdAt.json")
            AtomicFiles.writeTextAtomic(file, json.toString())
            runCatching {
                AiStoragePruner.pruneJsonDir(
                    dir,
                    AiStoragePruner.ANALYSIS_MAX_FILES,
                    AiStoragePruner.ANALYSIS_MAX_BYTES,
                    keep = file
                )
            }
        } catch (_: Exception) { /* 分析持久化失败不影响主流程 */ }
    }

    /** 一次训练的成绩快照：两种模式的「空/句、正确数、百分制」口径统一在这里 */
    internal data class AnalysisStats(val total: Int, val correct: Int, val percent: Int)

    /**
     * 取本次训练的成绩。反向默写按「句」计，句子挖空/字词挖空按「空」计；
     * percent 对前者是综合得分、对后者是平均相似度 —— 与 buildAnalysisScoreLine 同口径，
     * 别在别处再算一遍，否则顶部成绩条和 AI 读到的数据会不一致。
     */
    internal fun analysisStats(): AnalysisStats {
        if (getMode() == BlancallMode.REVERSE) {
            val r = getDictationCheckResult()
                ?: return AnalysisStats(0, 0, 0)
            val total = r.sentences.size
            val correct = r.sentences.count { it.result == AnswerChecker.Result.CORRECT }
            return AnalysisStats(total, correct, (r.overallScore * 100).toInt().coerceIn(0, 100))
        }
        val res = getCheckResults()
        val total = res.size
        val correct = res.values.count { it.result == AnswerChecker.Result.CORRECT }
        val sim = if (total > 0) res.values.map { it.similarity }.average().toFloat() else 0f
        return AnalysisStats(total, correct, (sim * 100).toInt().coerceIn(0, 100))
    }

    private fun buildAnalysisScoreLine(): String {
        val s = analysisStats()
        return if (getMode() == BlancallMode.REVERSE) {
            "综合得分 ${s.percent}%"
        } else {
            "正确 ${s.correct}/${s.total}，平均相似度 ${s.percent}%，共 ${s.total} 个空"
        }
    }

    private fun buildAnalysisMistakeSummary(): String {
        val lines = mutableListOf<String>()
        if (getMode() == BlancallMode.REVERSE) {
            getDictationCheckResult()?.sentences?.forEachIndexed { i, s ->
                if (s.result != AnswerChecker.Result.CORRECT) {
                    if (s.matchIndex < 0) {
                        lines.add("- 第${i + 1}处：未匹配到原文（可能漏背或张冠李戴）")
                    } else {
                        lines.add("- 第${i + 1}处：应为「${s.matchedOriginal?.take(20)}」实际「${s.userText.take(20)}」")
                    }
                }
            }
        } else {
            getCheckResults().entries.sortedBy { it.key }.forEach { (idx, d) ->
                if (d.result != AnswerChecker.Result.CORRECT) {
                    val typeName = when (d.result) {
                        // 这一路只按【位置上的字形不同】分型，判题里没有任何读音或字形的比对，
                        // 原先写给模型的「同音/形近误写」是文案不是判据 —— 模型会顺着它编出
                        // 「你把『己』写成了『已』，属形近字」这类它并没有依据的因果。
                        // 现在「形近」这条判据真的存在了（GlyphConfusables），所以两类分开说，
                        // 且形状取自判题结论，不让模型自己推断字形关系。
                        AnswerChecker.Result.TYPO -> "记成他字（同一位置写成了别的字）"
                        AnswerChecker.Result.GLYPH_CONFUSED -> "字形混淆（写成了形近字）"
                        AnswerChecker.Result.MISSING -> "漏字"
                        AnswerChecker.Result.EXTRA -> "多字"
                        AnswerChecker.Result.WRONG_ORDER -> "顺序颠倒"
                        else -> "不正确"
                    }
                    lines.add("- 空${idx + 1}（$typeName）：应为「${d.correctAnswer}」实际「${d.userAnswer}」")
                }
            }
        }
        return if (lines.isEmpty()) "本次全部作答正确（或未发现错误）" else lines.joinToString("\n")
    }

    /** reset() 清理训练分析状态（analysisJob 取消 + 三项复位） */
    fun clearAnalysisState() {
        analysisJob?.cancel()
        _trainingAnalysis.value = null
        _analysisLoading.value = false
        _analysisError.value = false
    }
}
