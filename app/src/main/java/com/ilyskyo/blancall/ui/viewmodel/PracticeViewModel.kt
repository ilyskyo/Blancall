// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.viewmodel

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.ui.geometry.Offset
import com.ilyskyo.blancall.algorithm.AnswerChecker
import com.ilyskyo.blancall.algorithm.AiClozeGenerator
import com.ilyskyo.blancall.algorithm.ArticleMemoryReads
import com.ilyskyo.blancall.algorithm.MemoryModelConfig
import com.ilyskyo.blancall.algorithm.PracticeCoverage
import com.ilyskyo.blancall.algorithm.BlancallGenerator
import com.ilyskyo.blancall.algorithm.CrossTextReview
import com.ilyskyo.blancall.algorithm.DictationMistakes
import com.ilyskyo.blancall.algorithm.DictationScorer
import com.ilyskyo.blancall.algorithm.DictationSentenceStates
import com.ilyskyo.blancall.algorithm.FsrsEngine
import com.ilyskyo.blancall.algorithm.PracticeContentOps
import com.ilyskyo.blancall.algorithm.RangeOps
import com.ilyskyo.blancall.algorithm.RatingPolicy
import com.ilyskyo.blancall.algorithm.SectionSplitter
import com.ilyskyo.blancall.algorithm.SentencePracticeRatings
import com.ilyskyo.blancall.algorithm.SentenceSplitter
import com.ilyskyo.blancall.algorithm.SentenceSelector
import com.ilyskyo.blancall.algorithm.WeaknessMath
import com.ilyskyo.blancall.data.model.AnsweredBlank
import com.ilyskyo.blancall.data.model.Article
import com.ilyskyo.blancall.data.model.MistakeDetail
import com.ilyskyo.blancall.data.model.PracticeRecord
import com.ilyskyo.blancall.data.model.PracticeState
import com.ilyskyo.blancall.data.model.PracticeStatus
import com.ilyskyo.blancall.data.ai.AiClient
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.data.repository.ArticleRepository
import com.ilyskyo.blancall.data.repository.BlankInk
import com.ilyskyo.blancall.data.repository.CustomClozeStore
import com.ilyskyo.blancall.data.repository.FsrsStateStore
import com.ilyskyo.blancall.data.repository.InkBatch
import com.ilyskyo.blancall.data.repository.InkStore
import com.ilyskyo.blancall.data.repository.RecordRepository
import com.ilyskyo.blancall.data.repository.ReviewSource
import com.ilyskyo.blancall.ui.theme.AppPrefs
import com.ilyskyo.blancall.ui.theme.ReminderPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class BlancallMode { SENTENCE, WORD, REVERSE }

/** 段落分层复习模式 */
enum class SectionMode { FULL, SELECTED, WEAKNESS }

/** 空数无法满足时的警告信息 */
data class BlankCountWarning(
    val requestedCount: Int,
    val maxBlanks: Int,
    val suggestedBlanks: Int,
    val actualCount: Int
)

/**
 * 句级错误率聚合：records 的 [PracticeRecord.mistakeSentenceIndices] 计数 → 归一化 0..1。
 * 仅适用于「同一篇文章/同一内容口径」的记录集（keys = 该口径的句子索引）；跨文记录请用
 * [crossSentenceErrorRates] 经 sources 映射。空输入/全无数据返回空表（调用方按"无数据"处理）。
 */
fun sentenceErrorRatesFromRecords(records: List<PracticeRecord>): Map<Int, Float> {
    val counts = mutableMapOf<Int, Float>()
    for (record in records) {
        for (idx in record.mistakeSentenceIndices) {
            counts[idx] = (counts[idx] ?: 0f) + 1f
        }
    }
    return rankScoresByMax(counts)
}

/**
 * 跨文练习的句级错误率：把各单篇记录（keys = 该篇全文句索引）经 [sources] 映射到混合句序。
 * 跨文会话自身的记录（articleId<=0，其索引是当次 mix 的坐标）无法跨组合复用，跳过。
 */
fun crossSentenceErrorRates(
    records: List<PracticeRecord>,
    sources: List<CrossTextReview.SourceInfo>
): Map<Int, Float> {
    if (sources.isEmpty()) return emptyMap()
    // (articleId, 原文句索引) → 混合句索引（sources 按混合句序一一对应）
    val lookup = HashMap<Long, MutableMap<Int, Int>>()
    sources.forEachIndexed { mixedIdx, s ->
        lookup.getOrPut(s.articleId) { mutableMapOf() }[s.sentenceIndex] = mixedIdx
    }
    val counts = mutableMapOf<Int, Float>()
    for (record in records) {
        if (record.articleId <= 0L) continue   // 跨文会话记录：坐标不可复用
        val bySentence = lookup[record.articleId] ?: continue
        for (idx in record.mistakeSentenceIndices) {
            val mixedIdx = bySentence[idx] ?: continue
            counts[mixedIdx] = (counts[mixedIdx] ?: 0f) + 1f
        }
    }
    return rankScoresByMax(counts)
}

/**
 * 计数 → 相对排名值（除以最大值；空表原样返回）。
 *
 * 它以前叫 `normalizeErrorCounts`、结果字段叫 `errorRate`，于是
 * `ranked.filter { it.errorRate > 0f }` 看上去像在读错误率，实际读的是
 * 「这一句历史上错过几次、与最差的那句比排第几」—— 错过一次就永远排得进去，永不衰减。
 * 单篇路径现在改喂 [WeaknessMath.sentenceWeakness]（真实比率），这里只留给跨文的混合坐标用。
 */
private fun rankScoresByMax(counts: MutableMap<Int, Float>): Map<Int, Float> {
    val max = counts.values.maxOrNull() ?: 0f
    if (max > 0f) counts.keys.forEach { counts[it] = (counts[it] ?: 0f) / max }
    return counts
}

/** 构建错误画像：从练习记录中提取每个句子/字/词的错误率 */
fun buildErrorProfile(records: List<PracticeRecord>): BlancallGenerator.ErrorProfile {
    // 句级错误率：由记录的 mistakeSentenceIndices（全文切句口径）聚合；无数据 = 空表
    val sentenceErrors = sentenceErrorRatesFromRecords(records)
    val charErrors = mutableMapOf<Char, Float>()
    val wordErrors = mutableMapOf<String, Float>()

    // 统计每种错误的出现次数和总练习次数（近似）
    for (record in records) {
        for (m in record.mistakes) {
            // 字符错误率
            m.correctAnswer.forEach { ch ->
                charErrors[ch] = (charErrors[ch] ?: 0f) + 1f
            }
            // 词错误率
            if (m.correctAnswer.length in 1..3) {
                wordErrors[m.correctAnswer] = (wordErrors[m.correctAnswer] ?: 0f) + 1f
            }
        }
    }

    // 归一化到 0-1
    val maxCharErr = charErrors.values.maxOrNull() ?: 1f
    val maxWordErr = wordErrors.values.maxOrNull() ?: 1f
    if (maxCharErr > 0) charErrors.keys.forEach { charErrors[it] = (charErrors[it] ?: 0f) / maxCharErr }
    if (maxWordErr > 0) wordErrors.keys.forEach { wordErrors[it] = (wordErrors[it] ?: 0f) / maxWordErr }

    return BlancallGenerator.ErrorProfile(
        sentenceErrorRates = sentenceErrors,
        charErrorRates = charErrors,
        wordErrorRates = wordErrors
    )
}

class PracticeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ArticleRepository(
        application.filesDir.resolve("articles.json").absolutePath
    )

    private val _article = MutableStateFlow<Article?>(null)
    val article: StateFlow<Article?> = _article.asStateFlow()

    internal val _mode = MutableStateFlow(BlancallMode.SENTENCE)
    val mode: StateFlow<BlancallMode> = _mode.asStateFlow()

    // 句子挖空
    internal val _sentenceCloze = MutableStateFlow<BlancallGenerator.SentenceClozeResult?>(null)
    val sentenceCloze: StateFlow<BlancallGenerator.SentenceClozeResult?> = _sentenceCloze.asStateFlow()

    // 字词挖空
    internal val _wordCloze = MutableStateFlow<BlancallGenerator.WordClozeResult?>(null)
    val wordCloze: StateFlow<BlancallGenerator.WordClozeResult?> = _wordCloze.asStateFlow()

    // 用户答案——两种模式各自独立保存，切换时不丢失
    internal val _sentenceAnswers = MutableStateFlow<Map<Int, String>>(emptyMap())
    internal val _wordAnswers = MutableStateFlow<Map<Int, String>>(emptyMap())
    val userAnswers: StateFlow<Map<Int, String>> = combine(
        _mode, _sentenceAnswers, _wordAnswers
    ) { mode, s, w ->
        when (mode) {
            BlancallMode.SENTENCE -> s
            BlancallMode.WORD -> w
            // 反向默写不按空作答：若这里返回句子模式的旧答案，
            // 练习页的 filledCount 会串成上一个模式的数字，进度条与「已答 N」全部失真。
            BlancallMode.REVERSE -> emptyMap()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _checkResults = MutableStateFlow<Map<Int, AnswerChecker.CheckDetail>>(emptyMap())
    val checkResults: StateFlow<Map<Int, AnswerChecker.CheckDetail>> = _checkResults.asStateFlow()

    internal val _isSubmitted = MutableStateFlow(false)
    val isSubmitted: StateFlow<Boolean> = _isSubmitted.asStateFlow()

    // 是否从上次的练习进度恢复（用于 PracticeScreen 跳过模式选择界面）
    private val _resumed = MutableStateFlow(false)
    val resumed: StateFlow<Boolean> = _resumed.asStateFlow()

    // 加载失败（文章不存在/被删除、跨文所选文章全部缺失）：UI 显示错误态，替代无限"正在生成挖空"
    private val _loadFailed = MutableStateFlow(false)
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    // 提交中（判分进行时），用于禁用提交按钮防重复点击 + UI 显示 loading
    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    // ── 错题墨迹缓冲（错题回顾）：每个空只保留**最后一次识别**的墨迹快照 ──
    // 重写/多次尝试直接覆盖，不按提交次数累积 —— 每次识别都在清空过的板上从同一位置起笔，
    // 累积后回看会全部叠在一起，看不出当时写的是什么。会话切换 / 落盘后清空（见 saveWrongInk）。
    private val inkBuffer = LinkedHashMap<Int, InkBatch>()

    internal val _totalBlanks = MutableStateFlow(0)
    val totalBlanks: StateFlow<Int> = _totalBlanks.asStateFlow()

    /** 本次练习对到期句的覆盖；LEGACY/非句子模式/段落模式为 null。 */
    private val _dueCoverage = MutableStateFlow<PracticeCoverage?>(null)
    val dueCoverage: StateFlow<PracticeCoverage?> = _dueCoverage.asStateFlow()
    private var dueSentenceIndices: Set<Int> = emptySet()

    // 字词挖空数量（0 = 自动）
    private val _wordBlankCount = MutableStateFlow(0)
    val wordBlankCount: StateFlow<Int> = _wordBlankCount.asStateFlow()

    // 是否启用默写提示（菜单"显示提示"开关，默认开启）：控制弱/强提示功能
    // 内容提示（淡显 → 自动填字）：初值取用户偏好，跨会话记住
    internal val _showHint = MutableStateFlow(AppPrefs.hintContentEnabled)
    val showHint: StateFlow<Boolean> = _showHint.asStateFlow()

    // 字数提示（该空几个字）：与内容提示相互独立，可任意组合
    internal val _hintLength = MutableStateFlow(AppPrefs.hintLengthEnabled)
    val hintLength: StateFlow<Boolean> = _hintLength.asStateFlow()

    // 标点提示（空内被挖去的标点照原样显示）：只给结构线索，不喂任何要默写的字
    internal val _hintPunctuation = MutableStateFlow(AppPrefs.hintPunctuationEnabled)
    val hintPunctuation: StateFlow<Boolean> = _hintPunctuation.asStateFlow()

    /**
     * 落笔即停、收笔即恢复：手写也走强弱提示，只是别在写着的时候弹出来。
     *
     * 放构造函数里而不是 UI 侧 `LaunchedEffect`：`StylusActivity` 是进程级单例，
     * 练习页重建（旋屏、配置变更）不该让订阅出现空窗，否则会漏掉一次落笔。
     */
    init {
        bindInkHintTimer()
    }

    // 双指缩放字号（练习页），默认 1.0x，范围 0.6x ~ 3.0x
    private val _fontScale = MutableStateFlow(1f)
    val fontScale: StateFlow<Float> = _fontScale.asStateFlow()
    fun adjustFontScale(factor: Float) {
        if (!factor.isFinite() || factor <= 0f) return
        _fontScale.value = (_fontScale.value * factor).coerceIn(0.6f, 3.0f)
    }
    fun resetFontScale() { _fontScale.value = 1f }

    // 空数警告提示
    private val _blankCountWarning = MutableStateFlow<BlankCountWarning?>(null)
    val blankCountWarning: StateFlow<BlankCountWarning?> = _blankCountWarning.asStateFlow()

    // 挖空策略
    private val _strategy = MutableStateFlow(BlancallGenerator.Strategy.BALANCED)
    val strategy: StateFlow<BlancallGenerator.Strategy> = _strategy.asStateFlow()

    // 古文模式
    private val _classicalMode = MutableStateFlow(false)
    val classicalMode: StateFlow<Boolean> = _classicalMode.asStateFlow()

    // ── AI 挖空（Pro 版）：状态与「难度采集 / 训练分析」逻辑已抽离到 PracticeAiController ──
    val ai = PracticeAiController(
        scope = viewModelScope,
        appContext = getApplication(),
        getArticle = { _article.value },
        getMode = { _mode.value },
        getCheckResults = { _checkResults.value },
        getDictationCheckResult = { _dictationCheckResult.value },
        getWeakHintCount = { _weakHintCount.value },
        getStrongHintCount = { _strongHintCount.value },
        getSectionMode = { _sectionMode.value },
        getSelectedSections = { _selectedSections.value },
        setStrategy = { _strategy.value = it },
        // AI 侧改写段落状态即视为放弃句级聚焦（否则会「AI 选了段落、实际仍只练旧窗口」）
        setSectionMode = { clearFocusWindow(); _sectionMode.value = it },
        setSelectedSections = { clearFocusWindow(); _selectedSections.value = it },
        regenerateCurrentModeViaAi = { regenerateCurrentModeViaAi() },
        regenerateCloze = { regenerateCloze() },
        generateDictationLocal = { generateDictationLocal() },
        onDifficultyCollectionCancelled = {
            when (_mode.value) {
                BlancallMode.SENTENCE -> {
                    _sentenceCloze.value = null
                    _sentenceAnswers.value = emptyMap()
                }
                BlancallMode.WORD -> {
                    _wordCloze.value = null
                    _wordAnswers.value = emptyMap()
                }
                BlancallMode.REVERSE -> {
                    _dictationResult.value = null
                    _dictationInput.value = ""
                }
            }
            _checkResults.value = emptyMap()
            _isSubmitted.value = false
            _dictationCheckResult.value = null
            _totalBlanks.value = 0
        }
    )

    val showDifficultyInfo: StateFlow<Boolean> get() = ai.showDifficultyInfo
    val difficulty: StateFlow<String> get() = ai.difficulty
    val customRequest: StateFlow<String> get() = ai.customRequest
    val isAiGenerating: StateFlow<Boolean> get() = ai.isAiGenerating
    val aiProgress: StateFlow<Int> get() = ai.aiProgress
    val aiError: StateFlow<String?> get() = ai.aiError

    // 以下对外方法签名保持不变（委托给 PracticeAiController），PracticeScreen 无需改动
    fun confirmDifficultyAndGenerate(difficultyLabel: String, custom: String, strategy: BlancallGenerator.Strategy = _strategy.value) =
        ai.confirmDifficultyAndGenerate(difficultyLabel, custom, strategy)
    fun cancelDifficultyCollection() = ai.cancelDifficultyCollection()
    fun skipAiAndGenerateLocal() = ai.skipAiAndGenerateLocal()
    fun confirmLocalClozeSettings(strategy: BlancallGenerator.Strategy, sectionMode: SectionMode, selected: Set<Int>) =
        ai.confirmLocalClozeSettings(strategy, sectionMode, selected)
    fun cancelAiGeneration() = ai.cancelAiGeneration()
    fun generateTrainingAnalysis() = ai.generateTrainingAnalysis()
    fun isAiAvailable() = ai.isAiAvailable()
    fun isAiClozeEnabled() = ai.isAiClozeEnabled()

    // 反向默写（段落打散默写）—— 把段落切成句子并打乱顺序作为线索，用户默写原文
    internal val _dictationResult = MutableStateFlow<BlancallGenerator.DictationResult?>(null)
    val dictationResult: StateFlow<BlancallGenerator.DictationResult?> = _dictationResult.asStateFlow()

    // 用户默写输入的整段文本
    internal val _dictationInput = MutableStateFlow("")
    val dictationInput: StateFlow<String> = _dictationInput.asStateFlow()

    // 反向默写整段判分结果
    private val _dictationCheckResult = MutableStateFlow<AnswerChecker.DictationCheckResult?>(null)
    val dictationCheckResult: StateFlow<AnswerChecker.DictationCheckResult?> = _dictationCheckResult.asStateFlow()

    // 段落分层（F3）
    private val _sections = MutableStateFlow<List<SectionSplitter.Section>>(emptyList())
    val sections: StateFlow<List<SectionSplitter.Section>> = _sections.asStateFlow()

    private val _sectionMode = MutableStateFlow(SectionMode.FULL)
    val sectionMode: StateFlow<SectionMode> = _sectionMode.asStateFlow()

    private val _selectedSections = MutableStateFlow<Set<Int>>(emptySet())
    val selectedSections: StateFlow<Set<Int>> = _selectedSections.asStateFlow()

    /**
     * 句级聚焦（句级薄弱榜「点一句去练」/ 练习记录单条错题「复习」）是否生效。
     *
     * 生效时挖空只覆盖 [activeFocusWindow] 那一块（目标句及其前后各几句），与段落选择无关；
     * UI 用它把顶栏的段落标签换成「聚焦」而不是误导性的「段落：自选 (1/1)」。
     */
    private val _focusWindowActive = MutableStateFlow(false)
    val focusWindowActive: StateFlow<Boolean> = _focusWindowActive.asStateFlow()

    /** 当前会话的句级聚焦窗口；null = 不聚焦（按段落模式生成）。internal 以便落盘侧写入 focusSentence */
    internal var activeFocusWindow: PracticeContentOps.FocusWindow? = null

    private val _rankedSections = MutableStateFlow<List<SectionSplitter.RankedSection>>(emptyList())
    val rankedSections: StateFlow<List<SectionSplitter.RankedSection>> = _rankedSections.asStateFlow()

    /**
     * 句子锚点表：**当前 effectiveContent 中的句子索引 → 该句在文章全文中的字符起始位置**。
     *
     * 判分时 blank 携带的 sentenceIndex 只相对 effectiveContent（段落模式下只是若干段落的拼接
     * 子集），与记忆热力图所用的「全文切句」口径不同——标题行在全文切句中独立成句，而段落
     * contentOnly 不含标题，两者会整体错位。记录字符位置可跨口径稳定对齐。
     *
     * 由 [buildSentenceAnchors] 在每次生成挖空时同步计算；为空表示尚未生成，
     * 此时判分不写 answeredSentenceStarts，热力图自动回退到整篇统计。
     */
    private val _sentenceAnchors = MutableStateFlow<List<Int>>(emptyList())
    val sentenceAnchors: StateFlow<List<Int>> = _sentenceAnchors.asStateFlow()

    // 沉浸模式（F4）
    private val _immersiveMode = MutableStateFlow(false)
    val immersiveMode: StateFlow<Boolean> = _immersiveMode.asStateFlow()

    /** 渐进式挖空密度等级：0=初级, 1=中级, 2=高级 */
    private val _progressiveLevel = MutableStateFlow(0)
    val progressiveLevel: StateFlow<Int> = _progressiveLevel.asStateFlow()

    /** 当前连续正确数（用于渐进升级） */
    private var consecutiveCorrect = 0

    /** 本次练习开始时间戳，提交时用于计算 duration（毫秒）。0 表示尚未开始 */
    internal var practiceStartTime: Long = 0L
    /** 恢复会话时保存的开始时刻；第一次 setMode 沿用它，之后才按新会话重置。 */
    private var pendingResumeStartAt: Long = 0L

    // 跨文本联动（F7）
    private val _isCrossMode = MutableStateFlow(false)
    val isCrossMode: StateFlow<Boolean> = _isCrossMode.asStateFlow()

    private val _crossSourceInfo = MutableStateFlow<List<CrossTextReview.SourceInfo>>(emptyList())
    val crossSourceInfo: StateFlow<List<CrossTextReview.SourceInfo>> = _crossSourceInfo.asStateFlow()

    private val _crossArticleTitles = MutableStateFlow<List<String>>(emptyList())
    val crossArticleTitles: StateFlow<List<String>> = _crossArticleTitles.asStateFlow()

    // 当前已加载的文章 id（幂等保护：旋转重建不重复加载，避免清空答案/重生成题目）
    private var loadedArticleId: Long? = null
    private var loadedArticleIds: List<Long>? = null

    /** 当前文章的所有练习记录（用于构建错误画像） */
    private var articleRecords: List<PracticeRecord> = emptyList()

    // 错误画像记忆化缓存：buildErrorProfile 为纯函数，仅在入参引用变化时重算，输出与原来完全一致
    private var errorProfileCache: BlancallGenerator.ErrorProfile? = null
    private var errorProfileCacheKey: List<PracticeRecord>? = null

    private fun errorProfileFor(records: List<PracticeRecord>): BlancallGenerator.ErrorProfile {
        // 跨文：句级错误率按 sources 映射到混合句序；记忆强度因子无单篇归属，取中性 1f
        // （不走单篇缓存：混合句序每次组合都不同）
        if (_isCrossMode.value) {
            return buildErrorProfile(records).copy(
                sentenceErrorRates = crossSentenceErrorRates(records, _crossSourceInfo.value),
                memoryFactor = 1f
            )
        }
        // 缓存只缓存错误率统计；memoryFactor 依赖 FSRS 实时留存率（随时间衰减），须每次现算
        val cachedProfile = errorProfileCache
        if (records === errorProfileCacheKey && cachedProfile != null) {
            return cachedProfile.copy(memoryFactor = currentMemoryFactor())
        }
        val p = buildErrorProfile(records).copy(
            // 单篇：段落排序改吃「现在有多弱」（真实比率 + 样本门槛），
            // 不再吃「历史上错过几次」的相对排名 —— 一句被练对之后它会自己退出薄弱池
            sentenceErrorRates = WeaknessMath.sentenceWeakness(
                records, _article.value?.content.orEmpty()
            ),
            memoryFactor = currentMemoryFactor()
        )
        errorProfileCache = p
        errorProfileCacheKey = records
        return p
    }

    /**
     * 当前文章的记忆强度因子（FSRS 导出），>1 表示记忆偏弱：
     * - 未练习过（无 FSRS 状态）→ 1f（中性，按历史错误策略即可）
     * - 留存率越低 → 因子越高（该多挖、更倾斜薄弱处）
     * - 遗忘次数多再小幅加码
     */
    private fun currentMemoryFactor(): Float {
        val articleId = _article.value?.id ?: return 1f
        val state = FsrsStateStore.getInstance(
            getApplication<Application>().filesDir.resolve("fsrs_state.json").absolutePath
        ).get(articleId) ?: return 1f
        if (state.reviewCount <= 0 || state.stability <= 0.0) return 1f
        val retention = FsrsEngine.retentionRate(state) // 0..1
        var factor = when {
            retention < 0.5 -> 1.45f
            retention < 0.7 -> 1.25f
            retention < 0.85 -> 1.10f
            else -> 1f
        }
        if (state.lapses >= 2) factor += 0.1f
        return factor.coerceIn(1f, 1.6f)
    }

    // 用于取消上一次生成的协程，防止竞态条件（快速切换文章/模式/策略时避免旧结果覆盖新结果）
    private var wordGenerateJob: Job? = null
    private var sentenceGenerateJob: Job? = null
    private var dictationGenerateJob: Job? = null
    private var loadJob: Job? = null

    // 推荐的挖空数量（根据文本长度自动计算）
    val recommendedWordBlankCount: Int
        get() {
            val chineseCount = _article.value?.content?.count { it in '一'..'鿿' } ?: 0
            return when {
                chineseCount <= 10 -> maxOf(1, chineseCount / 2)
                chineseCount <= 50 -> maxOf(3, chineseCount / 5)
                chineseCount <= 200 -> maxOf(5, chineseCount / 10)
                else -> maxOf(10, chineseCount / 20)
            }.coerceIn(1, 50)
        }

    fun loadArticle(
        articleId: Long,
        resume: Boolean = false,
        initialSectionMode: SectionMode? = null,
        focusSentence: Int = -1
    ) {
        // 幂等：旋转横屏等配置变更导致 Activity 重建时 LaunchedEffect 会重跑，
        // 同一篇文章直接跳过，避免清空已输入答案并重新生成题目。
        if (loadedArticleId == articleId) return
        loadedArticleId = articleId
        // 新会话：错题墨迹缓冲作废（防止上一场未提交的笔迹串入本场记录）
        inkBuffer.clear()
        // 切换到单篇：清理跨文/自定义/失败残留（防御：同一 VM 先后加载不同来源时互不污染；
        // configId 入口会在其后由 startCustomPractice 重新上锁）
        _isCrossMode.value = false
        _crossSourceInfo.value = emptyList()
        _crossArticleTitles.value = emptyList()
        activeCustomConfig = null
        activeReviewSource = ReviewSource.OTHER
        _customConfigName.value = null
        _loadFailed.value = false
        // 「继续练习」是否已恢复上次挖好的空（恢复成功时跳过 L426 重新生成）
        var resumeRestoredCloze = false
        // 取消上一次加载，防止快速切换文章时旧结果覆盖新结果
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            // 文章与历史记录读取放在 IO 线程，避免主线程阻塞
            val art = withContext(Dispatchers.IO) {
                try { repository.getArticleById(articleId) } catch (_: Exception) { null }
            } ?: run {
                _article.value = null
                _loadFailed.value = true
                return@launch
            }
            _article.value = art
            val recordRepo = RecordRepository.getInstance(
                getApplication<Application>().filesDir.resolve("records.json").absolutePath
            )
            articleRecords = withContext(Dispatchers.IO) {
                try { recordRepo.getByArticleId(articleId) } catch (_: Exception) { emptyList() }
            }
            // 读取上次未完成进度（IO 线程）
            val savedState = if (resume) {
                withContext(Dispatchers.IO) {
                    try {
                        val file = getApplication<Application>().filesDir.resolve("practice_state_${articleId}.json")
                        if (file.exists()) {
                            val json = org.json.JSONObject(file.readText())
                            PracticeState(
                                articleId = json.optLong("articleId", articleId),
                                mode = json.optString("mode", ""),
                                status = try { PracticeStatus.valueOf(json.optString("status", "IN_PROGRESS")) }
                                    catch (_: Exception) { PracticeStatus.IN_PROGRESS },
                                totalBlanks = json.optInt("totalBlanks", 0),
                                answeredCount = json.optInt("answeredCount", 0),
                                answers = json.optJSONObject("answers")?.keys()?.asSequence()
                                    ?.associate { k -> k.toInt() to json.getJSONObject("answers").getString(k) }
                                    ?: emptyMap(),
                                dictationInput = json.optString("dictationInput", ""),
                                clozeJson = if (json.has("clozeJson")) json.getString("clozeJson") else null,
                                configId = json.optLong("configId", 0L),
                                lastPracticeTime = json.optLong("lastPracticeTime", System.currentTimeMillis()),
                                // 上次是句级聚焦会话（点一句去练）：恢复时要按同一窗口重建锚点
                                focusSentence = json.optInt("focusSentence", -1),
                                contentHash = if (json.has("contentHash")) json.getString("contentHash") else null,
                                startedAt = json.optLong("startedAt", 0L),
                            )
                        } else null
                    } catch (_: Exception) { null }
                }
            } else null
            // 清空上一篇文章的答案与反向默写状态
            _sentenceAnswers.value = emptyMap()
            _wordAnswers.value = emptyMap()
            _checkResults.value = emptyMap()
            _isSubmitted.value = false
            _dictationInput.value = ""
            _dictationCheckResult.value = null
            // 切换文章：停止提示计时并清零提示统计
            stopAllBlankHints()
            _weakHintCount.value = 0
            _strongHintCount.value = 0
            strongHintedBlanks.clear()
            // 重置挖空数量为自动
            _wordBlankCount.value = 0
            // 重置段落选择
            _sectionMode.value = SectionMode.FULL
            _selectedSections.value = emptySet()
            // 句级聚焦（句级薄弱榜「点一句去练」/ 单条错题「复习」）：只练该句及其前后各几句。
            //
            // 旧实现是「选该句所在的那一段」，但段落按自然段切分：没有空行的文章（高考必背
            // 源文件就是「每句一行」）整篇只切出一段，于是「点一句」退化成「重做整篇」。
            // 现在按【句子】取窗口（PracticeContentOps.focusWindow），与段落粒度无关。
            //
            // 必须在恢复锚点之前算出来：聚焦窗口的句子索引从 0 起，若按整篇口径重建锚点，
            // 判分记录的句级归属会全指到文章开头（「继续练习」恢复聚焦会话时踩的就是这个）。
            val focusSentenceToUse = when {
                focusSentence >= 0 -> focusSentence
                savedState != null && savedState.focusSentence >= 0 -> savedState.focusSentence
                else -> -1
            }
            val focus = if (focusSentenceToUse >= 0) {
                PracticeContentOps.focusWindow(art.content, focusSentenceToUse)
            } else null
            activeFocusWindow = focus
            _focusWindowActive.value = focus != null
            // 应用恢复的练习进度（mode 必须在 _totalBlanks 计算前恢复，因为后者依赖前者）
            if (savedState != null) {
                val restoredMode = try { BlancallMode.valueOf(savedState.mode) } catch (_: Exception) { null }
                if (restoredMode != null) {
                    _mode.value = restoredMode
                    when (restoredMode) {
                        BlancallMode.SENTENCE -> _sentenceAnswers.value = savedState.answers
                        BlancallMode.WORD -> _wordAnswers.value = savedState.answers
                        BlancallMode.REVERSE -> _dictationInput.value = savedState.dictationInput
                    }
                    _resumed.value = true
                    // 恢复会话沿用第一次进入的计时起点：否则记录里的 duration 只从恢复那一刻算，
                    // 统计页的练习时长/速度会被低估。
                    if (savedState.startedAt > 0L) {
                        practiceStartTime = savedState.startedAt
                        pendingResumeStartAt = savedState.startedAt
                    }
                    // 恢复上次挖好的空（clozeJson）：直接复用上次挖空，无需重新生成/选难度。
                    // 但正文可能已被编辑：旧挖空的句子/空位不再对应当前正文，直接复用会把
                    // 判分与热力图静默挂到错误的句子上。这里用保存时写入的 MD5 校验一次；
                    // 旧数据没有 contentHash（null）时维持兼容，按可恢复处理。
                    val contentHashNow = com.ilyskyo.blancall.algorithm.ContentFingerprint.md5Hex(art.content)
                    val contentHashMatches = savedState.contentHash == null ||
                        savedState.contentHash == contentHashNow
                    if (!contentHashMatches) {
                        _sentenceCloze.value = null
                        _wordCloze.value = null
                        _dictationResult.value = null
                        _totalBlanks.value = 0
                        Toast.makeText(
                            getApplication(),
                            getApplication<Application>().getString(
                                com.ilyskyo.blancall.R.string.cloze_hash_mismatch
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    val restored = savedState.clozeJson
                    val restoredOk = contentHashMatches && when (restoredMode) {
                        BlancallMode.SENTENCE -> {
                            _sentenceCloze.value = restored?.let { BlancallGenerator.sentenceClozeFromJson(it) }
                            _sentenceCloze.value != null
                        }
                        BlancallMode.WORD -> {
                            _wordCloze.value = restored?.let { BlancallGenerator.wordClozeFromJson(it) }
                            _wordCloze.value != null
                        }
                        BlancallMode.REVERSE -> {
                            _dictationResult.value = restored?.let { BlancallGenerator.dictationFromJson(it) }
                            _dictationResult.value != null
                        }
                    }
                    resumeRestoredCloze = restoredOk
                    if (restoredOk) {
                        // 直接恢复挖空：进度条立即用保存的总空数显示（不延迟）
                        _totalBlanks.value = savedState.totalBlanks.coerceAtLeast(0)
                        // 恢复后重建锚点表：判分记录的句子归属与热力图依赖（缺锚点时提交会丢弃句级统计退回整篇）
                        // 聚焦会话必须按窗口口径重建 —— 恢复的挖空是窗口内的，锚点却按整篇算就会全错位
                        _sentenceAnchors.value = withContext(Dispatchers.Default) {
                            val window = activeFocusWindow
                            if (window != null) {
                                buildSentenceAnchors(
                                    art.content, window.section.text,
                                    listOf(window.section), setOf(window.section.index)
                                )
                            } else {
                                buildSentenceAnchors(art.content, art.content, SectionSplitter.split(art.content), emptySet())
                            }
                        }
                        // 恢复配置身份：上次是自定义练习时重新挂上锁定（配置已删除则降级为普通练习并提示）
                        if (savedState.configId > 0L) {
                            val cfg = withContext(Dispatchers.IO) {
                                try {
                                    CustomClozeStore.getInstance(getApplication<Application>().filesDir)
                                        .getConfig(articleId, savedState.configId)
                                } catch (_: Exception) {
                                    null
                                }
                            }
                            if (cfg != null) {
                                activeCustomConfig = cfg
                                _customConfigName.value = cfg.name
                                ai.difficultyConfirmed = true
                            } else {
                                Toast.makeText(
                                    getApplication(),
                                    getApplication<Application>().getString(
                                        com.ilyskyo.blancall.R.string.custom_config_deleted_resume
                                    ),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    } else {
                        // 旧记录无挖空 → 走统一入口（AI 开启时可能弹采集页）重新生成
                        ai.maybeCollectDifficultyIfNeeded()
                    }
                } else {
                    _resumed.value = false
                }
            } else {
                _resumed.value = false
            }
            // 空内容兜底
            if (art.content.isBlank()) {
                _sections.value = emptyList()
                _rankedSections.value = emptyList()
                _sentenceCloze.value = null
                _wordCloze.value = null
                _dictationResult.value = null
                _totalBlanks.value = 0
                return@launch
            }
            // 段落切分 + 错误率统计在后台线程完成（挖空由 regenerateCloze 统一生成）
            var secs: List<SectionSplitter.Section> = emptyList()
            var ranked: List<SectionSplitter.RankedSection> = emptyList()
            try {
                withContext(Dispatchers.Default) {
                    val errorProfile = errorProfileFor(articleRecords)
                    secs = SectionSplitter.split(art.content)
                    ranked = SectionSplitter.rankByErrorRate(secs, errorProfile.sentenceErrorRates)
                }
            } catch (_: Exception) { /* 切分失败保持空列表，UI 显示空态 */ }
            _sections.value = secs
            _rankedSections.value = ranked
            // 应用初始段落模式（薄弱集训等入口）：必须在生成挖空前应用，
            // 否则 regenerateCloze 会基于默认 FULL 模式生成全文
            when {
                // 聚焦时不按段落生成（内容由 activeFocusWindow 决定，见 generationScope），
                // 但把段落状态摆成「已选该句所在段」，让用户打开段落面板时看到的选中项与眼前练的内容大致对应
                focus != null -> {
                    _sectionMode.value = SectionMode.SELECTED
                    val container = secs.firstOrNull { focus.section.startChar >= it.startChar && focus.section.startChar < it.endChar }
                    _selectedSections.value = container?.let { setOf(it.index) } ?: emptySet()
                }
                initialSectionMode != null -> {
                    _sectionMode.value = initialSectionMode
                    _selectedSections.value = when (initialSectionMode) {
                        SectionMode.FULL -> secs.map { it.index }.toSet()
                        SectionMode.WEAKNESS -> {
                            val weak = weakSectionIndexes(ranked.map { it.section.index to it.errorRate })
                            if (weak.isEmpty()) secs.map { it.index }.toSet() else weak
                        }
                        SectionMode.SELECTED -> secs.map { it.index }.toSet()
                    }
                }
                else -> {
                    _sectionMode.value = SectionMode.FULL
                    _selectedSections.value = secs.map { it.index }.toSet()
                }
            }
            // 按已应用的段落模式统一生成挖空（内部读取 _article/_sections/_sectionMode/_selectedSections）
            // 「继续练习」已恢复上次挖好的空时跳过重新生成，保留恢复的挖空
            if (!resumeRestoredCloze) {
                regenerateCloze()
            }
        }
    }

    /** 跨文本联动：加载多篇文章混合练习 */
    fun loadArticles(articleIds: List<Long>) {
        // 幂等：旋转重建重跑时跳过，保护跨文本练习已输入答案
        if (loadedArticleIds == articleIds) return
        loadedArticleIds = articleIds
        // 新会话：错题墨迹缓冲作废（与 loadArticle 同一约定）
        inkBuffer.clear()
        _isCrossMode.value = articleIds.size > 1
        // 清理自定义练习残留（防御：同一 VM 先后加载不同来源时互不污染）
        activeCustomConfig = null
        activeReviewSource = ReviewSource.OTHER
        _customConfigName.value = null
        _loadFailed.value = false
        // 跨文本强制全篇：句级聚焦窗口不适用
        activeFocusWindow = null
        _focusWindowActive.value = false
        // 取消上一次加载，防止竞态
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val articles = withContext(Dispatchers.IO) {
                try { articleIds.mapNotNull { repository.getArticleById(it) } }
                catch (_: Exception) { emptyList() }
            }
            if (articles.isEmpty()) {
                // 所选文章全部不存在（已被删除）：进入错误态，避免无限"正在生成挖空"
                _article.value = null
                _loadFailed.value = true
                return@launch
            }

            val triples = articles.map { Triple(it.id, it.title, it.content) }
            val strat = _strategy.value
            val classical = _classicalMode.value

            // 先加载所有文章的练习记录合并（IO 线程），
            // 再后台做文本混合 + 段落切分 + 错误率统计 + 挖空
            val recordRepo = RecordRepository.getInstance(
                getApplication<Application>().filesDir.resolve("records.json").absolutePath
            )
            articleRecords = withContext(Dispatchers.IO) {
                try { articleIds.flatMap { recordRepo.getByArticleId(it) } }
                catch (_: Exception) { emptyList() }
            }

            var mixed: CrossTextReview.MixedContent? = null
            var secs: List<SectionSplitter.Section> = emptyList()
            var ranked: List<SectionSplitter.RankedSection> = emptyList()
            var sentenceResult: BlancallGenerator.SentenceClozeResult? = null
            var wordResult: BlancallGenerator.WordClozeResult? = null
            var dictationResult: BlancallGenerator.DictationResult? = null
            var anchors: List<Int> = emptyList()
            try {
                withContext(Dispatchers.Default) {
                    mixed = CrossTextReview.mix(triples)
                    val content = mixed?.content.orEmpty()
                    if (content.isNotBlank()) {
                        // 错误画像：句级错误率按 sources 映射到混合句序（跨文记录自身跳过）；
                        // 记忆强度因子无单篇归属，取中性 1f（新 VM/复用 VM 行为一致）
                        val errorProfile = buildErrorProfile(articleRecords).copy(
                            sentenceErrorRates = crossSentenceErrorRates(articleRecords, mixed?.sources.orEmpty()),
                            memoryFactor = 1f
                        )
                        secs = SectionSplitter.split(content)
                        ranked = SectionSplitter.rankByErrorRate(secs, errorProfile.sentenceErrorRates)
                        val effectiveContent = getEffectiveContent(content, secs)
                        sentenceResult = BlancallGenerator.generateSentenceCloze(
                            effectiveContent, errorProfile = errorProfile, strategy = strat
                        )
                        wordResult = BlancallGenerator.generateWordCloze(
                            effectiveContent, errorProfile = errorProfile, strategy = strat, classicalMode = classical
                        )
                        dictationResult = BlancallGenerator.generateDictation(effectiveContent)
                        // 跨文本模式强制全篇：锚点即全文切句位置
                        anchors = buildSentenceAnchors(
                            content, effectiveContent, secs, secs.map { it.index }.toSet()
                        )
                    }
                }
            } catch (e: Exception) {
                // 协程被取消（跨文本模式快速切换）时必须继续上抛，否则下方会把旧结果覆盖为 null
                if (e is kotlinx.coroutines.CancellationException) throw e
                /* 生成失败保持 null，UI 显示空态 */
            }

            val mixedContent = mixed ?: return@launch
            _crossSourceInfo.value = mixedContent.sources
            _crossArticleTitles.value = mixedContent.articleTitles

            _article.value = Article(
                id = -1L,
                title = articles.joinToString(" · ") { it.title },
                author = articles.map { it.author.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString(" · "),
                content = mixedContent.content
            )

            // 清空状态
            _sentenceAnswers.value = emptyMap()
            _wordAnswers.value = emptyMap()
            _checkResults.value = emptyMap()
            _isSubmitted.value = false
            _dictationInput.value = ""
            _dictationCheckResult.value = null
            stopAllBlankHints()
            _weakHintCount.value = 0
            _strongHintCount.value = 0
            strongHintedBlanks.clear()
            _wordBlankCount.value = 0
            _sectionMode.value = SectionMode.FULL
            _selectedSections.value = emptySet()

            val content = mixedContent.content
            if (content.isBlank()) {
                _sections.value = emptyList()
                _rankedSections.value = emptyList()
                _sentenceCloze.value = null
                _wordCloze.value = null
                _dictationResult.value = null
                _sentenceAnchors.value = emptyList()
                _totalBlanks.value = 0
                return@launch
            }
            _sections.value = secs
            _selectedSections.value = secs.map { it.index }.toSet()
            _rankedSections.value = ranked
            _sentenceCloze.value = sentenceResult
            _wordCloze.value = wordResult
            _dictationResult.value = dictationResult
            _sentenceAnchors.value = anchors
            _totalBlanks.value = when (_mode.value) {
                BlancallMode.SENTENCE -> sentenceResult?.blanks?.size ?: 0
                BlancallMode.WORD -> wordResult?.blanks?.size ?: 0
                BlancallMode.REVERSE -> dictationResult?.clauses?.size ?: 0
            }
        }
    }

    fun setMode(newMode: BlancallMode) {
        _mode.value = newMode
        _totalBlanks.value = when (newMode) {
            BlancallMode.SENTENCE -> _sentenceCloze.value?.blanks?.size ?: 0
            BlancallMode.WORD -> _wordCloze.value?.blanks?.size ?: 0
            BlancallMode.REVERSE -> _dictationResult.value?.clauses?.size ?: 0
        }
        // 选定模式即开始计时（重做时重置起点）。
        // 恢复会话的第一次 setMode 沿用保存的开始时刻，避免把 duration 从恢复瞬间重算。
        practiceStartTime = pendingResumeStartAt.takeIf { it > 0L } ?: System.currentTimeMillis()
        pendingResumeStartAt = 0L
        ai.maybeCollectDifficultyIfNeeded()
    }

    /**
     * 用户从模式选择页点选一个模式。AI 开启时先进入难度采集页，
     * 待用户确认难度后再生成；本地模式下直接使用已预生成的内容。
     */
    fun onModeChosen(newMode: BlancallMode) {
        // setMode 内已统一处理 AI 难度采集页（AI 开启且未确认过难度时弹出）
        setMode(newMode)
    }






    val trainingAnalysis: StateFlow<String?> get() = ai.trainingAnalysis
    val analysisLoading: StateFlow<Boolean> get() = ai.analysisLoading
    val analysisError: StateFlow<Boolean> get() = ai.analysisError





    /**
     * 顶部标题滑动 / 唤醒菜单切换模式：AI 开启时按用户上次选定的难度重新生成；
     * 本地模式下内容已预生成，直接切换即可。
     */
    fun switchMode(newMode: BlancallMode) {
        // 拖标题是高频手势，模式没变就别取消+重启在跑的那一轮生成：
        // 每次重启都会把等待重新计时，用户越拖越等不到结果。
        if (newMode == _mode.value) return
        setMode(newMode)
        // 未确认过难度/设置时 setMode 已弹出采集页，等待确认，不立即生成
        if (ai.difficultyConfirmed) {
            regenerateCurrentModeViaAi()
        }
    }

    /**
     * 按当前模式重新生成挖空：AI 开启走 AI（返回坐标→本地解码挖空），
     * 反向默写 / AI 不可用时回到本地算法。调用方负责管理模式与答案状态。
     */
    private fun regenerateCurrentModeViaAi() {
        val mode = _mode.value
        // 「使用AI挖空」关闭、或用户已选择「使用本地算法」时：一律走本地算法
        val useAi = isAiClozeEnabled() && !ai.useLocalCloze
        if (!useAi) {
            if (mode == BlancallMode.REVERSE) generateDictationLocal() else regenerateCloze()
            return
        }
        ai.aiGenerateJob?.cancel()
        // 取消是异步的：先把加载页收起来，等新一轮真正跑起来再点亮。
        // 不这么做的话，新一轮若在开头就返回（正文为空等），上一轮那个被取消的协程
        // 永远不会再执行收尾，页面就永久停在「正在连接 AI…」。
        ai._isAiGenerating.value = false
        // 只让当前轮次有权改动生成相关的 UI 状态，见 PracticeAiController.aiGenerationSeq
        val generationToken = ai.beginAiGeneration()
        startAiStallWatchdog(mode, generationToken)
        ai.aiGenerateJob = viewModelScope.launch {
            val content = _article.value?.content ?: return@launch
            val recordsSnapshot = articleRecords
            val secs = _sections.value
            val scope = generationScope(content, secs)
            val effectiveContent = scope.content
            if (effectiveContent.isBlank()) return@launch

            ai._isAiGenerating.value = true
            ai._aiError.value = null
            ai._aiProgress.value = 0
            try {
                val profile = AiConfigStore.activeChatProfile ?: run {
                    ai._isAiGenerating.value = false
                    regenerateCloze()
                    return@launch
                }
                val sentences = SentenceSplitter.split(effectiveContent)
                if (sentences.isEmpty()) {
                    ai._isAiGenerating.value = false
                    regenerateCloze()
                    return@launch
                }
                // 锚点与 AI 挖空同源（都基于 effectiveContent 切句），必须同步更新，
                // 否则判分时 sentenceIndex 无法换算成全文字符位置。
                _sentenceAnchors.value = withContext(Dispatchers.Default) {
                    buildSentenceAnchors(content, effectiveContent, scope.sections, scope.selected)
                }
                // 切换到该模式时先清空旧答案与结果态
                when (mode) {
                    BlancallMode.SENTENCE -> _sentenceAnswers.value = emptyMap()
                    BlancallMode.WORD -> _wordAnswers.value = emptyMap()
                    BlancallMode.REVERSE -> {}
                }
                _checkResults.value = emptyMap()
                _isSubmitted.value = false
                _dictationCheckResult.value = null

                val dictationClauses = if (mode == BlancallMode.REVERSE) {
                    BlancallGenerator.generateDictation(effectiveContent).clauses
                } else emptyList()

                // 清单放不下全文时，AI 只能看到前缀。此时继续用 AI 结果会「只挖前半篇」，
                // 直接回退本地算法保证完整覆盖，并把原因告诉用户。
                // 句子挖空的清单粒度是分句（与本地同一套切分），分句比句子多得多，
                // 必须用同一份清单判断截断，否则「清单放得下」是假的。
                val requestItems = when (mode) {
                    BlancallMode.REVERSE -> dictationClauses
                    BlancallMode.SENTENCE -> AiClozeGenerator.sentenceClauseItems(sentences)
                    else -> sentences
                }
                if (requestItems.isNotEmpty() &&
                    AiClozeGenerator.coveredItemCount(requestItems) < requestItems.size
                ) {
                    ai._isAiGenerating.value = false
                    ai._aiError.value = getApplication<Application>().getString(
                        com.ilyskyo.blancall.R.string.ai_cloze_too_long_local
                    )
                    if (mode == BlancallMode.REVERSE) generateDictationLocal() else regenerateCloze()
                    return@launch
                }

                // 采集页确认过的策略（均衡/薄弱优先/全覆盖）随请求一起发给 AI
                val strategyLabel = AiClozeGenerator.strategyLabel(_strategy.value)
                // 「薄弱优先」必须把本地算出的历史错句编号一起发过去：
                // 旧提示词声称会优先挖历史易错内容，但模型根本拿不到这份数据，只能瞎猜。
                // 这里的句子编号与 effectiveContent 的切句口径一致（与本地生成同源）。
                val weakSentenceIndices = if (_strategy.value == BlancallGenerator.Strategy.WEAKNESS_FOCUS) {
                    errorProfileFor(recordsSnapshot).rebasedForFocus().sentenceErrorRates
                        .entries
                        .sortedByDescending { it.value }
                        .take(AiClozeGenerator.MAX_WEAK_HINTS)
                        .map { it.key }
                        .toSet()
                } else emptySet()
                val messages = when (mode) {
                    BlancallMode.SENTENCE -> listOf(
                        AiClient.ChatMessage("system", AiClozeGenerator.buildSystemPrompt()),
                        AiClient.ChatMessage(
                            "user",
                            AiClozeGenerator.buildSentenceRequest(
                                effectiveContent, sentences, ai._difficulty.value,
                                ai._customRequest.value, strategyLabel, weakSentenceIndices
                            )
                        )
                    )
                    BlancallMode.WORD -> listOf(
                        AiClient.ChatMessage("system", AiClozeGenerator.buildSystemPrompt()),
                        AiClient.ChatMessage(
                            "user",
                            AiClozeGenerator.buildWordRequest(
                                effectiveContent, sentences, ai._difficulty.value,
                                ai._customRequest.value, strategyLabel, weakSentenceIndices
                            )
                        )
                    )
                    BlancallMode.REVERSE -> listOf(
                        AiClient.ChatMessage("system", AiClozeGenerator.buildSystemPrompt()),
                        AiClient.ChatMessage(
                            "user",
                            AiClozeGenerator.buildDictationRequest(
                                effectiveContent, dictationClauses, ai._difficulty.value,
                                ai._customRequest.value, strategyLabel
                            )
                        )
                    )
                }

                val sb = StringBuilder()
                // 进度口径 = 已收到的字符（正文 + 思考过程）。
                // 思考型模型在思考阶段正文一个字都不吐，只按正文长度算进度会让看门狗把
                // 「正在思考」误判成「连接卡死」，把本来能成的请求杀掉。
                // 两个来源在不同线程上报（内容在主协程、思考在 IO 生产者），所以用原子计数。
                val receivedChars = java.util.concurrent.atomic.AtomicInteger(0)
                // Keystore 解密放 IO 线程（部分设备硬件安全模块在主线程调用会阻塞/异常）
                val apiKey = withContext(Dispatchers.IO) { profile.decryptApiKey() }
                // 总超时兜底：AI 服务端空流/极慢时（SSE 不结束），超时后视为失败回退本地，
                // 避免"一直加载"。取消（用户点击本地生成 / 切换模式）不受影响。
                val completed = withTimeoutOrNull(AI_GENERATE_TIMEOUT_MS) {
                    AiClient.streamChat(
                        profile.baseUrl, apiKey, profile.model, messages,
                        onReasoning = { n -> ai._aiProgress.value = receivedChars.addAndGet(n) }
                    ).collect {
                        sb.append(it)
                        ai._aiProgress.value = receivedChars.addAndGet(it.length)
                    }
                    true
                } ?: false
                if (!completed) {
                    throw AiClient.AiException(
                        getApplication<Application>().getString(
                            if (sb.isEmpty()) com.ilyskyo.blancall.R.string.ai_error_long_wait
                            else com.ilyskyo.blancall.R.string.ai_error_generation_timeout
                        )
                    )
                }
                // 快速返回但没有任何有效内容（部分中转服务返回了无法解析的格式）→ 回退本地
                if (sb.isEmpty()) {
                    throw AiClient.AiException(
                        getApplication<Application>().getString(com.ilyskyo.blancall.R.string.ai_error_invalid_cloze)
                    )
                }

                when (mode) {
                    BlancallMode.SENTENCE -> {
                        val result = AiClozeGenerator.buildSentenceResult(
                            sentences,
                            AiClozeGenerator.decodeClauseIndices(sb.toString(), sentences)
                        )
                        // 解码为空 → 同样视为失败，回退本地（避免"超快但没挖空"）
                        if (result.blanks.isEmpty()) {
                            throw AiClient.AiException(
                                getApplication<Application>().getString(com.ilyskyo.blancall.R.string.ai_error_invalid_cloze)
                            )
                        }
                        _sentenceCloze.value = result
                        _totalBlanks.value = result.blanks.size
                    }
                    BlancallMode.WORD -> {
                        val result = AiClozeGenerator.buildWordResult(
                            sentences,
                            AiClozeGenerator.decodeWordRanges(sb.toString())
                        )
                        // 解码为空 → 视为失败，回退本地（避免"超快但没挖空"）
                        if (result.blanks.isEmpty()) {
                            throw AiClient.AiException(
                                getApplication<Application>().getString(com.ilyskyo.blancall.R.string.ai_error_invalid_cloze)
                            )
                        }
                        _wordCloze.value = result
                        _totalBlanks.value = result.blanks.size
                    }
                    BlancallMode.REVERSE -> {
                        val result = AiClozeGenerator.buildDictationResult(
                            dictationClauses,
                            AiClozeGenerator.decodeWordRanges(sb.toString())
                        )
                        _dictationResult.value = result
                        _totalBlanks.value = result.clauses.size
                    }
                }
                ai._isAiGenerating.value = false
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 用户主动取消（生成页"本地生成"/切换模式）：向上传播，不吞取消
                throw e
            } catch (e: Exception) {
                ai._isAiGenerating.value = false
                ai._aiError.value = (e as? AiClient.AiException)?.messageFor(getApplication())
                    ?: e.message.orEmpty()
                // 失败回退本地算法，保证练习始终可用
                try {
                    if (mode == BlancallMode.REVERSE) generateDictationLocal() else regenerateCloze()
                } catch (_: Exception) { }
            }
        }
    }

    /**
     * 无进展看门狗：AI 挖空一旦卡住，界面必须能自己收场。
     *
     * 为什么不能只靠 [withTimeoutOrNull]：网络读取是阻塞式的（HttpURLConnection 的 readLine），
     * 超时只能把协程标记为取消，传不进阻塞的 socket 读里 —— 要等到底层读超时（120 秒）才回来。
     * 这段时间界面就一直是「正在连接 AI…」；用户这时再拖一次标题，又会取消重启，
     * 于是每拖一次都把等待清零，永远等不到结果。
     *
     * 这里改为盯「进度是否还在往前走」：连续 [AI_STALL_TIMEOUT_MS] 没有任何新字符就判定卡死，
     * 立刻收起加载页、给出提示并回退本地算法 —— 练习始终可用，页面不会永久卡住。
     */
    private fun startAiStallWatchdog(mode: BlancallMode, token: Int) {
        ai.aiWatchdogJob?.cancel()
        ai.aiWatchdogJob = viewModelScope.launch {
            var lastProgress = -1
            var lastChangeAt = System.currentTimeMillis()
            while (true) {
                delay(AI_STALL_POLL_MS)
                // 已被新一轮取代 / 已正常收尾（加载页已收起）：本轮看门狗使命结束
                if (!ai.isCurrentAiGeneration(token) || !ai._isAiGenerating.value) return@launch
                val progress = ai._aiProgress.value
                if (progress != lastProgress) {
                    lastProgress = progress
                    lastChangeAt = System.currentTimeMillis()
                } else if (System.currentTimeMillis() - lastChangeAt >= AI_STALL_TIMEOUT_MS) {
                    ai.invalidateAiGeneration()
                    ai.aiGenerateJob?.cancel()
                    ai._isAiGenerating.value = false
                    ai._aiError.value = getApplication<Application>().getString(
                        com.ilyskyo.blancall.R.string.ai_error_long_wait
                    )
                    try {
                        if (mode == BlancallMode.REVERSE) generateDictationLocal() else regenerateCloze()
                    } catch (_: Exception) { }
                    return@launch
                }
            }
        }
    }

    /** 仅重新生成反向默写（打散），不触碰句子/字词结果，避免覆盖 AI 内容。 */
    private fun generateDictationLocal() {
        dictationGenerateJob?.cancel()
        dictationGenerateJob = viewModelScope.launch {
            val content = _article.value?.content ?: return@launch
            val secs = _sections.value
            val effectiveContent = generationScope(content, secs).content
            var res: BlancallGenerator.DictationResult? = null
            try {
                withContext(Dispatchers.Default) {
                res = BlancallGenerator.generateDictation(effectiveContent)
            }
        } catch (e: Exception) {
            // 协程被取消时必须继续上抛，否则下方 _dictationResult.value = res 会写入 null/旧值
            if (e is kotlinx.coroutines.CancellationException) throw e
        }
        _dictationResult.value = res
            if (_mode.value == BlancallMode.REVERSE) {
                _totalBlanks.value = res?.clauses?.size ?: 0
            }
        }
    }

    fun setStrategy(newStrategy: BlancallGenerator.Strategy) {
        _strategy.value = newStrategy
        // 策略变更 → 重新生成（AI 挖空开启时连同难度/需求一起发给 AI，否则本地重新挖空）
        if (isAiClozeEnabled() && ai.showDifficultyInfo.value.not()) {
            regenerateCurrentModeViaAi()
        } else if (ai.showDifficultyInfo.value.not()) {
            regenerateCloze()
        }
    }

    fun setClassicalMode(enabled: Boolean) {
        _classicalMode.value = enabled
        regenerateCloze()
    }

    // ── 段落分层管理（F3）──

    /**
     * 薄弱集训的选段判据（全类只这一份）。
     *
     * 旧写法是 `ranked.filter { it.errorRate > 0f }`：那个 errorRate 其实是「与最差段落的相对比值」，
     * 于是「曾经错过一次」= 永久薄弱，同一段被反复推给一个早就练熟的用户，而 FSRS 知道它已经不弱了。
     * 单篇路径现在吃 [WeaknessMath.sentenceWeakness] 的真实比率，门槛按比率定；
     * 跨文只有混合坐标下的相对排名值，门槛另立一个（见常量注释）。
     */
    private fun weakSectionIndexes(ranked: List<Pair<Int, Float>>): Set<Int> =
        WeaknessMath.weakSectionIndexes(
            ranked,
            if (_isCrossMode.value) WeaknessMath.WEAK_RELATIVE_THRESHOLD
            else WeaknessMath.WEAK_RATE_THRESHOLD
        )

    fun setSectionMode(mode: SectionMode) {
        // 用户显式改段落模式即视为放弃句级聚焦，否则会「面板里全选、实际仍只练那一小块」
        clearFocusWindow()
        _sectionMode.value = mode
        val secs = _sections.value
        when (mode) {
            SectionMode.FULL -> _selectedSections.value = secs.map { it.index }.toSet()
            SectionMode.WEAKNESS -> {
                // 自动选中「现在仍然弱」的段落（判据见 weakSectionIndexes）
                val ranked = _rankedSections.value
                val weak = weakSectionIndexes(ranked.map { it.section.index to it.errorRate })
                _selectedSections.value = if (weak.isEmpty()) secs.map { it.index }.toSet() else weak
            }
            SectionMode.SELECTED -> { /* 保持当前选择不变 */ }
        }
        regenerateCloze()
    }

    fun toggleSection(sectionIndex: Int) {
        clearFocusWindow()
        val current = _selectedSections.value.toMutableSet()
        if (current.contains(sectionIndex)) {
            if (current.size > 1) {  // 至少保留一个段落
                current.remove(sectionIndex)
            }
        } else {
            current.add(sectionIndex)
        }
        _selectedSections.value = current
        regenerateCloze()
    }

    fun selectAllSections() {
        clearFocusWindow()
        val all = _sections.value.map { it.index }.toSet()
        // 已全选 → 取消全选（保留第一个，避免无段落可用）；否则全选
        _selectedSections.value = if (_selectedSections.value == all) {
            all.firstOrNull()?.let { setOf(it) } ?: all
        } else {
            all
        }
        regenerateCloze()
    }

    /** 结束句级聚焦（用户主动改段落选择时调用） */
    private fun clearFocusWindow() {
        if (activeFocusWindow != null) {
            activeFocusWindow = null
            _focusWindowActive.value = false
        }
    }

    // ── 沉浸模式管理（F4）──

    fun toggleImmersiveMode() {
        _immersiveMode.value = !_immersiveMode.value
        if (_immersiveMode.value) {
            // 进入沉浸模式时重置渐进等级
            _progressiveLevel.value = 0
            consecutiveCorrect = 0
        }
    }

    /** 渐进升级：连续正确达到阈值时提升挖空密度 */
    fun recordProgressiveResult(allCorrect: Boolean, submitted: Boolean) {
        if (!submitted || !_immersiveMode.value) return
        if (allCorrect) {
            consecutiveCorrect++
            if (consecutiveCorrect >= 3 && _progressiveLevel.value < 2) {
                _progressiveLevel.value = _progressiveLevel.value + 1
                consecutiveCorrect = 0
            }
        } else {
            consecutiveCorrect = maxOf(0, consecutiveCorrect - 1)
        }
    }

    /** 获取渐进密度对应的挖空比例（占分句总数百分比） */
    fun getProgressiveDensity(): Float = when (_progressiveLevel.value) {
        0 -> 0.15f  // 初级：挖少量
        1 -> 0.33f  // 中级：挖三分之一
        2 -> 0.50f  // 高级：挖一半
        else -> 0.20f
    }

    /** 根据渐进等级重新生成挖空 */
    fun regenerateForProgressive() {
        regenerateCloze()
    }

    /** 根据当前段落模式获取实际用于挖空的文本内容 */
    /** 段落选择模式下的有效正文；纯逻辑见 [PracticeContentOps.effectiveContent]，此处只注入当前状态 */
    private fun getEffectiveContent(fullContent: String, secs: List<SectionSplitter.Section>): String =
        PracticeContentOps.effectiveContent(
            fullContent = fullContent,
            sections = secs,
            isFullMode = _sectionMode.value == SectionMode.FULL,
            selected = _selectedSections.value
        )

    /**
     * 生成用的「有效正文 + 段落/选择口径」。
     *
     * 句级聚焦优先于段落选择：聚焦会话只覆盖目标句及其前后各几句（见 [activeFocusWindow]）。
     * **所有生成入口（本地重生成 / AI 生成 / 反向默写 / 改挖空数量 / 重做）都必须经这里取内容**，
     * 否则换个入口就漏出整篇 —— 那正是「点一句去练却要做整篇」的复发路径。
     */
    private class GenerationScope(
        val content: String,
        val sections: List<SectionSplitter.Section>,
        val selected: Set<Int>
    )

    private fun generationScope(content: String, secs: List<SectionSplitter.Section>): GenerationScope {
        val focus = activeFocusWindow
        return if (focus != null) {
            GenerationScope(focus.section.text, listOf(focus.section), setOf(focus.section.index))
        } else {
            GenerationScope(getEffectiveContent(content, secs), secs, _selectedSections.value)
        }
    }

    /**
     * 聚焦会话下把句级错误率表从【全文句序】平移到【窗口句序】；非聚焦原样返回。
     * 不平移的话「薄弱优先」策略会去打错分句（窗口里第 0 句其实是全文第 from 句）。
     */
    private fun BlancallGenerator.ErrorProfile.rebasedForFocus(): BlancallGenerator.ErrorProfile {
        val focus = activeFocusWindow ?: return this
        return copy(
            sentenceErrorRates = PracticeContentOps.shiftSentenceErrorRates(
                sentenceErrorRates, -focus.firstSentenceIndex, focus.sentenceCount
            )
        )
    }

    /**
     * 构建「effectiveContent 句子索引 → 该句在全文中的字符起始位置」锚点表，见 [_sentenceAnchors]。
     *
     * 两步定位：
     * 1. 按选中段落的字符区间，把子集内偏移换算为全文**近似**位置；
     * 2. 用句子文本在全文切句结果中**精确**匹配；句子重复出现时取位置最近者。
     *
     * 近似位置只用于重复句消歧，因此段落行首尾 trim 造成的几字符误差不会影响最终归属。
     */
    private fun buildSentenceAnchors(
        fullContent: String,
        effectiveContent: String,
        secs: List<SectionSplitter.Section>,
        selected: Set<Int>
    ): List<Int> = PracticeContentOps.buildSentenceAnchors(
        fullContent = fullContent,
        effectiveContent = effectiveContent,
        sections = secs,
        selected = selected
    )

    private fun regenerateCloze() {
        val articleSnapshot = _article.value ?: return
        val content = articleSnapshot.content
        if (content.isBlank()) return
        // 自定义挖空练习进行中：禁止常规重生成覆盖自定义挖空
        // （进入练习时 loadArticle 完成阶段会调用本函数，与 startCustomPractice 存在时序竞态）
        if (activeCustomConfig != null) return
        val secs = _sections.value
        // 内容与段落口径一次性快照：effectiveContent 与锚点表必须同源，否则会错位
        // （句级聚焦优先于段落选择，见 generationScope）
        val scope = generationScope(content, secs)
        val effectiveContent = scope.content
        val recordsSnapshot = articleRecords
        val strat = _strategy.value
        val classical = _classicalMode.value
        val modeSnapshot = _mode.value
        _dueCoverage.value = null
        dueSentenceIndices = emptySet()
        // 只有整篇、句子模式、投影口径才自动聚焦到期句；段落/句窗/旧口径不改生成范围。
        val canFocusDue = MemoryModelConfig.model == ArticleMemoryReads.Model.SENTENCE_PROJECTION &&
            modeSnapshot == BlancallMode.SENTENCE &&
            articleSnapshot.id > 0L &&
            effectiveContent == content
        // 取消上一次重生成，避免段落/策略快速切换时旧结果竞态覆盖
        sentenceGenerateJob?.cancel()
        wordGenerateJob?.cancel()
        dictationGenerateJob?.cancel()
        val job = viewModelScope.launch {
            // 结果先存局部变量，withContext 返回后在 Main 线程统一赋值，
            // 避免从 Dispatchers.Default 直接写 StateFlow 与 loadArticle 的 Main 线程写入交错竞态
            var sentenceResult: BlancallGenerator.SentenceClozeResult? = null
            var wordResult: BlancallGenerator.WordClozeResult? = null
            var dictationResult: BlancallGenerator.DictationResult? = null
            var anchors: List<Int> = emptyList()
            val dueFocus = if (canFocusDue) {
                withContext(Dispatchers.IO) {
                    val store = FsrsStateStore.getInstance(
                        getApplication<Application>().filesDir.resolve("fsrs_state.json").absolutePath
                    )
                    store.awaitLoaded()
                    SentenceSelector.dueSentenceIndices(
                        article = articleSnapshot,
                        sentenceStates = store.allSentenceStates(),
                    )
                }.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            dueSentenceIndices = dueFocus.orEmpty()
            _dueCoverage.value = dueFocus?.let { PracticeCoverage(it.size, 0) }
            try {
                withContext(Dispatchers.Default) {
                    val errorProfile = errorProfileFor(recordsSnapshot).rebasedForFocus()
                    sentenceResult = BlancallGenerator.generateSentenceCloze(
                        effectiveContent, errorProfile = errorProfile, strategy = strat,
                        focusSentenceIndices = dueFocus,
                    )
                    wordResult = BlancallGenerator.generateWordCloze(
                        effectiveContent, errorProfile = errorProfile, strategy = strat, classicalMode = classical
                    )
                    dictationResult = BlancallGenerator.generateDictation(effectiveContent)
                    anchors = buildSentenceAnchors(content, effectiveContent, scope.sections, scope.selected)
                }
            } catch (e: Exception) {
                // 协程被取消（如自定义配置应用后取消本任务）时必须继续上抛，
                // 否则取消后会执行下方赋值，把刚应用的自定义挖空覆盖为 null/旧值
                if (e is kotlinx.coroutines.CancellationException) throw e
                /* 保持旧值，避免崩溃 */
            }
            _sentenceCloze.value = sentenceResult
            _wordCloze.value = wordResult
            _dictationResult.value = dictationResult
            _sentenceAnchors.value = anchors
            _totalBlanks.value = when (_mode.value) {
                BlancallMode.SENTENCE -> sentenceResult?.blanks?.size ?: 0
                BlancallMode.WORD -> wordResult?.blanks?.size ?: 0
                BlancallMode.REVERSE -> dictationResult?.clauses?.size ?: 0
            }
            // 挖空换了位置，答案必须一起作废。
            //
            // 答案 Map 的 key 是「空序号」，不是「空的身份」：换了段落 / 切了策略 / 开了古文模式，
            // 同一序号指向的是完全不同的文字。旧实现只替换 cloze、不动答案，于是屏幕上会冒出
            // 「自己没答过的答案」，提交后按错位的文字判分，错题本、弱点雷达、FSRS 一起污染。
            _sentenceAnswers.value = emptyMap()
            _wordAnswers.value = emptyMap()
            _dictationInput.value = ""
            _hintChars.value = emptyMap()
            strongHintedBlanks.clear()
            blankInputVersions.clear()
        }
        sentenceGenerateJob = job
        wordGenerateJob = job
        dictationGenerateJob = job
    }

    /**
     * 进入自定义挖空练习：按配置的「句索引 + 句内区间」确定性构造对应模式的挖空结果，
     * 复用该模式的作答/判分/进度恢复链路，判分评分与默认模式完全一致。
     * 强制整篇模式（段落选择清空）保证配置的句子索引与全文切句口径对齐。
     * modeStr = SENTENCE / WORD / REVERSE（配置编辑器里选定的目标模式）。
     */
    /** 自定义练习进行中显示的配置名（非空 = 自定义模式锁定，禁止切换模式/策略/段落） */
    private val _customConfigName = MutableStateFlow<String?>(null)
    val customConfigName: StateFlow<String?> = _customConfigName.asStateFlow()

    internal var activeCustomConfig: CustomClozeStore.CustomConfig? = null

    /** 当前自定义/一次性练习的来源；普通练习为 OTHER，由提交路径按模式补默认来源。 */
    internal var activeReviewSource: ReviewSource = ReviewSource.OTHER

    /**
     * 用一套配置直接开始自定义练习（配置选择浮层调用）。
     * @return 是否成功应用；false = 配置与当前文章内容不匹配（已自动解除锁定并回退随机生成），
     *         调用方只需提示用户，不会进入"锁定 + 死界面"状态。
     */
    fun startCustomPractice(
        config: CustomClozeStore.CustomConfig,
        source: ReviewSource = ReviewSource.CUSTOM_CLOZE,
    ): Boolean {
        // 新会话：错题墨迹缓冲作废（同 loadArticle 的约定）
        inkBuffer.clear()
        // 先上锁再应用：拦截 loadArticle 完成阶段的在途 regenerateCloze（时序竞态）
        activeCustomConfig = config
        activeReviewSource = source
        _customConfigName.value = config.name
        val ok = try {
            applyCustomPractice(config.blanks, config.mode)
        } catch (_: Exception) {
            false   // 极端异常兜底：绝不让练习页崩溃
        }
        if (!ok) {
            // 应用失败：解除锁定并回退随机生成，避免锁定 UI + 无限"正在生成挖空"
            activeCustomConfig = null
            activeReviewSource = ReviewSource.OTHER
            _customConfigName.value = null
            regenerateCloze()
        }
        return ok
    }

    /**
     * 跨文复习「自定义挖空」：按文章分别应用各自选定的配置 ——
     * 每篇文章的配置只作用于该文章自己的句子（经 [CrossTextReview.mapCustomClozeRanges]
     * 按 sources 映射到混合句序）。
     *
     * 统一以「句子挖空」呈现（各配置自身的目标模式可能不同，句子挖空是空位位置的通用呈现）。
     * 同时构造一份「混合坐标」的合成配置挂到 [activeCustomConfig]：重做时按同一套空位重建，
     * 不开锁让 UI 保持一致（不落盘、id 为 -1，不参与记录恢复）。
     *
     * @return 是否成功应用；false = 没有任何可应用的标注（调用方提示并保持选择浮层）
     */
    fun startCrossCustomPractice(configsByArticle: Map<Long, CustomClozeStore.CustomConfig>): Boolean {
        if (!_isCrossMode.value || configsByArticle.isEmpty()) return false
        val content = _article.value?.content ?: return false
        if (content.isBlank()) return false
        val sentences = SentenceSplitter.split(content)
        val sources = _crossSourceInfo.value
        if (sentences.isEmpty() || sources.isEmpty()) return false

        // 按文章配置 → 混合句坐标的空位映射（纯函数，已单测）
        val bySentence = CrossTextReview.mapCustomClozeRanges(sentences, sources, configsByArticle)
        if (bySentence.isEmpty()) return false

        // 新会话：错题墨迹缓冲作废（同 loadArticle 的约定）
        inkBuffer.clear()
        // 取消在途生成/加载，防止竞态覆盖（跨文加载与单篇生成任务均取消）
        loadJob?.cancel()
        sentenceGenerateJob?.cancel()
        wordGenerateJob?.cancel()
        dictationGenerateJob?.cancel()
        ai.aiGenerateJob?.cancel()
        // 取消后由本方法直接接管内容与加载态：必须同时收掉「AI 正在生成挖空」页，
        // 否则被取消的那轮协程不会再有收尾动作，页面会永久停在加载态
        ai.invalidateAiGeneration()
        ai._isAiGenerating.value = false

        // 锁定 + 重做可重建的合成配置（空位已是混合内容坐标）
        activeReviewSource = ReviewSource.CUSTOM_CLOZE
        activeCustomConfig = CustomClozeStore.CustomConfig(
            id = -1L,
            name = getApplication<Application>().getString(com.ilyskyo.blancall.R.string.custom_cloze),
            createdAt = 0L,
            blanks = bySentence.entries.sortedBy { it.key }.flatMap { (s, ranges) ->
                ranges.map { CustomClozeStore.BlankSpec(s, it.first, it.last + 1) }
            },
            mode = "SENTENCE",
        )
        _customConfigName.value = getApplication<Application>().getString(
            com.ilyskyo.blancall.R.string.custom_cloze_cross_name,
            configsByArticle.size
        )

        // 状态清理（与 applyCustomPractice 同口径）
        _sectionMode.value = SectionMode.FULL
        _selectedSections.value = emptySet()
        clearFocusWindow()
        _sentenceAnswers.value = emptyMap()
        _wordAnswers.value = emptyMap()
        _checkResults.value = emptyMap()
        _isSubmitted.value = false
        _dictationInput.value = ""
        _dictationCheckResult.value = null
        stopAllBlankHints()
        _weakHintCount.value = 0
        _strongHintCount.value = 0
        strongHintedBlanks.clear()
        ai.difficultyConfirmed = true

        _mode.value = BlancallMode.SENTENCE
        val result = BlancallGenerator.buildCustomSentenceCloze(content, bySentence)
        _sentenceCloze.value = result
        _wordCloze.value = null
        _dictationResult.value = null
        _totalBlanks.value = result.blanks.size
        // 整篇模式：锚点即全文切句位置（判分记录的句子归属与热力图依赖）
        _sentenceAnchors.value = buildSentenceAnchors(content, content, SectionSplitter.split(content), emptySet())
        practiceStartTime = System.currentTimeMillis()
        return true
    }

    /**
     * 按配置构造并应用挖空；成功返回 true。
     * 失败（内容缺失 / 配置为空 / 规范化后无任何有效空）不改变任何状态，由调用方决定降级。
     */
    private fun applyCustomPractice(blanks: List<CustomClozeStore.BlankSpec>, modeStr: String = "WORD"): Boolean {
        val content = _article.value?.content ?: return false
        if (content.isBlank() || blanks.isEmpty()) return false
        val sentences = SentenceSplitter.split(content)

        // 合并相邻/重叠区间并过滤越界（统一口径 RangeOps.normalizeClampedRanges；
        // 旧实现 a 可被 coerce 到句长 → coerceIn(len+1, len) 抛"空区间"崩溃，
        // 文章内容变短后应用旧配置即触发）
        val bySentence = blanks.filter { it.s in sentences.indices }
            .groupBy { it.s }
            .mapValues { (s, list) ->
                RangeOps.normalizeClampedRanges(sentences[s].length, list.map { it.a until it.b })
            }
            .filterValues { it.isNotEmpty() }
        if (bySentence.isEmpty()) return false

        // 取消在途生成，防止竞态覆盖
        sentenceGenerateJob?.cancel()
        wordGenerateJob?.cancel()
        dictationGenerateJob?.cancel()
        ai.aiGenerateJob?.cancel()
        // 由本地自定义挖空接管内容：AI 加载页必须一起收掉，否则被取消的那轮不会再收尾
        ai.invalidateAiGeneration()
        ai._isAiGenerating.value = false

        // 强制整篇模式，句子索引与全文切句对齐
        _sectionMode.value = SectionMode.FULL
        _selectedSections.value = emptySet()
        clearFocusWindow()
        // 答案清理与 _wordAnswers 对称：同 VM 二次应用配置时旧答案会错位到新空序
        _sentenceAnswers.value = emptyMap()
        _wordAnswers.value = emptyMap()
        _checkResults.value = emptyMap()
        _isSubmitted.value = false
        _dictationInput.value = ""
        _dictationCheckResult.value = null
        stopAllBlankHints()
        _weakHintCount.value = 0
        _strongHintCount.value = 0
        strongHintedBlanks.clear()
        // 已有自定义配置 → 视同已确认过设置，避免后续模式切换弹采集页
        ai.difficultyConfirmed = true

        when (modeStr) {
            "SENTENCE" -> {
                _mode.value = BlancallMode.SENTENCE
                val result = BlancallGenerator.buildCustomSentenceCloze(content, bySentence)
                _sentenceCloze.value = result
                _wordCloze.value = null
                _dictationResult.value = null
                _totalBlanks.value = result.blanks.size
            }
            "REVERSE" -> {
                _mode.value = BlancallMode.REVERSE
                val result = BlancallGenerator.buildCustomDictation(content, bySentence.keys)
                _dictationResult.value = result
                _sentenceCloze.value = null
                _wordCloze.value = null
                _totalBlanks.value = result.clauses.size
            }
            else -> {
                _mode.value = BlancallMode.WORD
                data class Sel(val sIdx: Int, val range: IntRange, val text: String)
                val all = bySentence.entries.sortedBy { it.key }.flatMap { (s, ranges) ->
                    ranges.map { Sel(s, it, sentences[s].substring(it.first, it.last + 1)) }
                }
                // 构造显示文本（从后往前替换为 ___），收集空位
                val builders = sentences.map { StringBuilder(it) }.toMutableList()
                for (sel in all.sortedWith(compareByDescending<Sel> { it.sIdx }.thenByDescending { it.range.first })) {
                    builders[sel.sIdx].replace(sel.range.first, sel.range.last + 1, "___")
                }
                val resultBlanks = mutableListOf<BlancallGenerator.WordBlankInfo>()
                val resultSentences = mutableListOf<BlancallGenerator.WordClozeSentence>()
                var globalIdx = 0
                for (s in sentences.indices) {
                    val idxs = mutableListOf<Int>()
                    all.filter { it.sIdx == s }.sortedBy { it.range.first }.forEach { sel ->
                        resultBlanks.add(BlancallGenerator.WordBlankInfo(globalIdx, sel.text, sel.range.first))
                        idxs.add(globalIdx)
                        globalIdx++
                    }
                    resultSentences.add(BlancallGenerator.WordClozeSentence(builders[s].toString(), idxs))
                }
                val result = BlancallGenerator.WordClozeResult(
                    resultSentences, resultBlanks, resultSentences.joinToString("\n") { it.text },
                    maxBlanks = resultBlanks.size, suggestedBlanks = resultBlanks.size
                )
                _wordCloze.value = result
                _sentenceCloze.value = null
                _dictationResult.value = null
                _totalBlanks.value = result.blanks.size
            }
        }

        // 整篇模式：锚点即全文切句位置（判分记录的句子归属与热力图依赖）
        _sentenceAnchors.value = buildSentenceAnchors(content, content, SectionSplitter.split(content), emptySet())
        practiceStartTime = System.currentTimeMillis()
        return true
    }

    /** 设置字词挖空数量并重新生成 */
    fun setWordBlankCount(count: Int) {
        _wordBlankCount.value = count
        _blankCountWarning.value = null  // 清除旧警告
        wordGenerateJob?.cancel()
        wordGenerateJob = viewModelScope.launch {
            val content = _article.value?.content ?: return@launch
            val secs = _sections.value
            val scope = generationScope(content, secs)
            val effectiveContent = scope.content
            _wordAnswers.value = emptyMap()
            val recordsSnapshot = articleRecords
            val strat = _strategy.value
            val classical = _classicalMode.value
            var result: BlancallGenerator.WordClozeResult? = null
            var anchors: List<Int> = emptyList()
            try {
                withContext(Dispatchers.Default) {
                    val errorProfile = errorProfileFor(recordsSnapshot)
                    result = BlancallGenerator.generateWordCloze(
                        effectiveContent, count = count, errorProfile = errorProfile,
                        strategy = strat, classicalMode = classical
                    )
                    anchors = buildSentenceAnchors(content, effectiveContent, scope.sections, scope.selected)
                }
            } catch (e: Exception) {
                // 协程被取消（如快速切换挖空数）时必须继续上抛，否则下方会把 _wordCloze 覆盖为 null/旧值
                if (e is kotlinx.coroutines.CancellationException) throw e
                /* 生成失败保持旧值，避免崩溃 */
            }
            _wordCloze.value = result
            _sentenceAnchors.value = anchors
            if (_mode.value == BlancallMode.WORD) {
                _totalBlanks.value = result?.blanks?.size ?: 0
            }
            // 检查是否需要警告：用户指定了空数但实际生成不一致
            val r = result
            if (count > 0 && r != null && r.blanks.size != count) {
                _blankCountWarning.value = BlankCountWarning(
                    requestedCount = count,
                    maxBlanks = r.maxBlanks,
                    suggestedBlanks = r.suggestedBlanks,
                    actualCount = r.blanks.size
                )
            }
        }
    }

    fun toggleHint() {
        _showHint.value = !_showHint.value
        AppPrefs.hintContentEnabled = _showHint.value
        // 关闭时立即停止所有提示计时与淡显
        if (!_showHint.value) stopAllBlankHints()
    }

    /** 切换「字数提示」（空位旁标出这一空几个字） */
    fun toggleHintLength() {
        _hintLength.value = !_hintLength.value
        AppPrefs.hintLengthEnabled = _hintLength.value
    }

    /** 切换「标点提示」（空内被挖去的标点照原样显示） */
    fun toggleHintPunctuation() {
        _hintPunctuation.value = !_hintPunctuation.value
        AppPrefs.hintPunctuationEnabled = _hintPunctuation.value
    }

    fun dismissBlankCountWarning() {
        _blankCountWarning.value = null
    }

    fun useSuggestedBlankCount() {
        val warning = _blankCountWarning.value ?: return
        setWordBlankCount(warning.suggestedBlanks)
    }

    fun updateAnswer(blankIndex: Int, answer: String) {
        setAnswerText(blankIndex, answer)
        // 提示联动：任何键入都会重置该空的提示计时（用户主动输入优先）
        blankInputVersions[blankIndex] = (blankInputVersions[blankIndex] ?: 0) + 1
        maybeStartBlankHint(blankIndex)
    }

    // ═══════════════════════════════════════════
    //  填空辅助提示（弱提示淡显 / 强提示自动填入）
    //  流程：某空 10s 无输入 → 淡显下一字（5s）→ 再 5s 无输入 → 自动填入 → 立刻淡显下一字循环
    // 统计弱(淡显)/强(自动填入)次数并写入练习记录，AI 训练分析也会读取。
    // ═══════════════════════════════════════════
    internal val _hintChars = MutableStateFlow<Map<Int, Char>>(emptyMap())
    /** 每个空当前要淡显的下一个字符（key=blankIndex） */
    val hintChars: StateFlow<Map<Int, Char>> = _hintChars.asStateFlow()

    /** 反向默写（整段输入）当前要淡显的下一个字符；null=无提示 */
    internal val _dictationHint = MutableStateFlow<Char?>(null)
    val dictationHint: StateFlow<Char?> = _dictationHint.asStateFlow()

    internal var dictationHintJob: Job? = null
    internal var dictationInputVersion = 0

    internal val _weakHintCount = MutableStateFlow(0)
    /** 弱提示次数：淡显了下一个字 */
    val weakHintCount: StateFlow<Int> = _weakHintCount.asStateFlow()

    internal val _strongHintCount = MutableStateFlow(0)
    /** 强提示次数：自动帮填了一个字 */
    val strongHintCount: StateFlow<Int> = _strongHintCount.asStateFlow()

    /**
     * 被「强提示自动填入」过的空下标。
     *
     * 这些空的答案不是用户回忆出来的：判分仍按文本走（写出来的确实是正确答案），
     * 但**整篇评级要封顶到 HARD**（见 [resolveRating] 的 hintCeiling）。
     * 否则干等 20 秒让系统把字填满就能拿 EASY 与最长间隔，
     * 等于把「间隔重复」变成「等提示」。
     */
    internal val strongHintedBlanks = mutableSetOf<Int>()

    internal val blankHintJobs = mutableMapOf<Int, Job>()
    internal val blankInputVersions = mutableMapOf<Int, Int>()

    /**
     * 最近一次启动提示计时的空。
     *
     * 收笔后据此恢复计时（见 [resumeHintTimer]）：不用「当前聚焦的空」是因为
     * 弹层里写的是弹层对应的空，焦点可能在别处，恢复到错的空会让提示串位。
     */
    internal var lastHintedBlank: Int? = null



    /** 更新反向默写的整段输入文本 */
    fun updateDictationInput(text: String) {
        // 防御：超长输入截断（渲染与判分的双重保护，防止极端输入导致性能/内存问题）
        _dictationInput.value = if (text.length > 50_000) text.take(50_000) else text
        // 提示联动：任何键入都会重置提示计时
        dictationInputVersion++
        startDictationHint()
    }

    /**
     * 手写墨迹上报（错题回顾）：[strokes] 是**整次识别的快照**（不是被消费的几笔）。
     *
     * 每个空只留最后一份：同一识别的多次上屏重复上报同一快照，覆盖即可；
     * 重写/多次尝试则整份替换 —— 旧批次一旦留下，回看时会和新画面叠在一起。
     * 只缓存在内存（量级 = 一次练习的错题数）；落盘在 [submitInternal] 按 mistakes
     * 过滤后随记录一起完成（只存答错空），见 [saveWrongInk]。
     */
    fun recordInkSnapshot(blankIndex: Int, strokes: List<List<Offset>>, boardW: Int, boardH: Int) {
        // 设置项关闭时不再存档（已存数据保留，见设置页「清空已存的错题墨迹」）
        if (!AppPrefs.keepInkEnabled) return
        if (strokes.isEmpty() || boardW <= 0 || boardH <= 0) return
        inkBuffer[blankIndex] = InkBatch(boardW, boardH, strokes)
    }

    fun submitAnswers() {
        // 提交中防重复点击
        if (_isSubmitting.value) return
        // 反向默写走独立的整段判分路径
        if (_mode.value == BlancallMode.REVERSE) {
            submitDictation()
        } else {
            submitInternal(partial = false)
        }
    }

    /** 部分提交：仅批改已填写的答案，空白不计入错误；反向默写模式下仅保存整段输入不判分 */
    fun submitPartial() {
        if (_mode.value == BlancallMode.REVERSE) {
            val articleId = _article.value?.id ?: return
            // 跨文练习（articleId=-1）不写进度：不同组合会互相覆盖且无法恢复，明确不支持续练
            if (articleId <= 0L) return
            val input = _dictationInput.value
            if (input.isBlank()) return
            viewModelScope.launch { savePracticeState(articleId, emptyMap(), input) }
            return
        }
        // 一个空都没填时不能进入提交链：提交后 results 为空、评分卡不显示、
        // 输入区又被隐藏，页面会卡在「已交卷但没有分数」的死状态。
        val answers = when (_mode.value) {
            BlancallMode.SENTENCE -> _sentenceAnswers.value
            BlancallMode.WORD -> _wordAnswers.value
            BlancallMode.REVERSE -> emptyMap()
        }
        if (answers.values.none { it.isNotBlank() }) return
        submitInternal(partial = true)
    }

    /** 反向默写提交：用整段判分算法比对用户默写与原文 */
    fun submitDictation() {
        if (_isSubmitting.value) return
        val articleId = _article.value?.id ?: return
        val dictation = _dictationResult.value ?: return
        val userInput = _dictationInput.value
        if (userInput.isBlank()) return
        // 判分放在后台线程，长文本编辑距离计算可能耗时
        val originalSentences = dictation.clauses
        val inputSnapshot = userInput
        val originalText = originalSentences.joinToString("")
        _isSubmitting.value = true
        viewModelScope.launch {
            val (checkResult, similarity) = withContext(Dispatchers.Default) {
                try {
                    val check = AnswerChecker.checkDictation(originalSentences, inputSnapshot)
                    // 连续相似度：原文整段 vs 用户默写（混合双通道评分，供 FSRS 评级与实验）
                    val sim = DictationScorer.score(originalText, inputSnapshot)
                    check to sim
                }
                // Throwable 兜底：编辑距离计算可能抛 Error（如 OOM），绝不能闪退
                catch (_: Throwable) {
                    AnswerChecker.DictationCheckResult(emptyList(), 0f, 0f, 0f, 0f) to 0f
                }
            }
            _dictationCheckResult.value = checkResult
            _isSubmitted.value = true
            // 提交完成：AI 开启时自动生成训练分析
            generateTrainingAnalysis()
            // 记录今天已学习（用于连续天数统计 + 智能提醒）
            ReminderPrefs.recordStudyToday()
            // 保存练习记录：用综合得分换算"正确数"
            val recordRepo = RecordRepository.getInstance(
                getApplication<Application>().filesDir.resolve("records.json").absolutePath
            )
            val total = checkResult.sentences.size.coerceAtLeast(1)
            val correctCount = (checkResult.overallScore * total).toInt()
            val rating = resolveRating(similarity, if (total > 0) correctCount.toFloat() / total else 0f)
            // 反向默写的错处也要带来源文章：跨文默写时 clause 不等于 SentenceSplitter 的句子
            // （还会按逗号/顿号细分），必须先把分句映射回混合句，再映射到来源文章。
            val dictationMistakes = DictationMistakes.assemble(originalSentences, checkResult)
            val crossSources = if (articleId > 0L) emptyList() else _crossSourceInfo.value
            val crossSentences = if (articleId > 0L) emptyList()
            else SentenceSplitter.split(_article.value?.content.orEmpty())
            val clauseSentenceIndices = if (articleId > 0L) emptyList()
            else CrossTextReview.clauseSentenceIndices(originalSentences, crossSentences)
            val mistakes = if (articleId > 0L) {
                dictationMistakes
            } else {
                dictationMistakes.map { mistake ->
                    val sentenceIdx = clauseSentenceIndices.getOrNull(mistake.blankIndex) ?: -1
                    val source = crossSources.getOrNull(sentenceIdx)
                    mistake.copy(
                        sentenceIndex = source?.sentenceIndex ?: mistake.sentenceIndex,
                        sentenceText = crossSentences.getOrNull(sentenceIdx).orEmpty(),
                        articleId = source?.articleId ?: -1L,
                    )
                }
            }
            var savedRecordId = 0L
            try {
                // 接住返回值：错题墨迹旁路存档要用记录 id（见 saveWrongInk）
                val saved = recordRepo.insert(
                    PracticeRecord(
                        articleId = articleId,
                        sourceArticleIds = if (articleId > 0L) emptyList()
                        else _crossSourceInfo.value.map { it.articleId }.distinct(),
                        mode = _mode.value.name,
                        totalBlanks = total,
                        correctCount = correctCount,
                        mistakes = mistakes,
                        duration = if (practiceStartTime > 0) System.currentTimeMillis() - practiceStartTime else 0L,
                        similarity = similarity,
                        rating = rating.value,
                        weakHints = _weakHintCount.value,
                        strongHints = _strongHintCount.value
                    )
                )
                savedRecordId = saved?.id ?: 0L
                // 反向默写现在也有逐空错题结构（见 DictationMistakes）；墨迹缓冲仍按原样清 ——
                // 默写没有单空位可挂笔迹，错题回顾对这一模式仍只显示文字明细
                saveWrongInk(saved)
            } catch (_: Exception) { /* 记录失败不影响主流程 */ }
            // 累计一次「完成一次练习」：赞赏邀请的门槛依据（见 ui/common/DonationInvite.kt）。
            // 计在真正的提交事件上而不是 UI 层 —— 评分卡是 LazyColumn 的 item，
            // 在 UI 层用 rememberSaveable 防重复会把「重做同一篇再提交」也一起吃掉，
            // 而 Blancall 的核心用法就是反复练同一篇，那样门槛会退化成「5 篇不同文章」。
            AppPrefs.noteDonationCompletion()
            // 更新 FSRS 记忆状态（自适应调度）
            val dictationSource = if (articleId > 0L) ReviewSource.DICTATION else ReviewSource.CROSS_DICTATION
            updateFsrsState(articleId, rating, dictationSource, savedRecordId)
            // 同篇与跨文都逐句写回：同篇以前只写篇级，句子卡永远不知道这次默写；
            // 跨文没有篇级归属，但每一句都有来源文章。两条路径共用同一套分句映射。
            val fullSentences = if (articleId > 0L) {
                SentenceSplitter.split(_article.value?.content.orEmpty())
            } else {
                crossSentences
            }
            val clauseToSentence = if (articleId > 0L) {
                CrossTextReview.clauseSentenceIndices(originalSentences, fullSentences)
            } else {
                clauseSentenceIndices
            }
            val perSentence = DictationSentenceStates.build(
                clauses = originalSentences,
                check = checkResult,
                sentences = fullSentences,
                clauseToSentence = clauseToSentence,
                sentenceKeyOf = { sentenceIdx ->
                    val ownerId = if (articleId > 0L) {
                        articleId
                    } else {
                        crossSources.getOrNull(sentenceIdx)?.articleId
                    }
                    if (ownerId == null) {
                        null
                    } else {
                        fullSentences.getOrNull(sentenceIdx)
                            ?.let { SentenceSelector.sentenceKey(ownerId, it) }
                    }
                },
                ratingOf = { similarity, accuracy -> resolveRating(similarity, accuracy) },
            )
            updateSentenceStates(perSentence, dictationSource, savedRecordId)
            // 反向默写完整提交后清除进度文件
            clearPracticeState(articleId)
        }.also { it.invokeOnCompletion { _isSubmitting.value = false } }
    }

    private fun submitInternal(partial: Boolean) {
        val articleId = _article.value?.id ?: return
        val mode = _mode.value
        // 提交后停止所有填空提示（弱/强提示计时）
        stopAllBlankHints()
        val answers = when (mode) {
            BlancallMode.SENTENCE -> _sentenceAnswers.value
            BlancallMode.WORD -> _wordAnswers.value
            // 反向默写不应进入此路径
            BlancallMode.REVERSE -> return
        }
        val sentenceCloze = _sentenceCloze.value
        val wordCloze = _wordCloze.value
        _isSubmitting.value = true
        viewModelScope.launch {
            // 判分放后台线程：AnswerChecker.check 内部 levenshtein/LCS 为 O(m*n)，
            // 长答案或大空数下主线程同步执行会卡 UI/ANR
            val results = mutableMapOf<Int, AnswerChecker.CheckDetail>()
            withContext(Dispatchers.Default) {
                try {
                    when (mode) {
                        BlancallMode.SENTENCE -> {
                            val blancall = sentenceCloze ?: return@withContext
                            blancall.blanks.forEachIndexed { index, blank ->
                                val user = answers[index] ?: ""
                                if (partial && user.isBlank()) return@forEachIndexed
                                results[index] = AnswerChecker.check(blank.originalText, user)
                            }
                        }
                        BlancallMode.WORD -> {
                            val blancall = wordCloze ?: return@withContext
                            blancall.blanks.forEachIndexed { index, blank ->
                                val user = answers[index] ?: ""
                                if (partial && user.isBlank()) return@forEachIndexed
                                results[index] = AnswerChecker.check(blank.originalChar, user)
                            }
                        }
                        BlancallMode.REVERSE -> return@withContext
                    }
                } catch (_: Exception) { /* 判分异常不崩，结果为空 */ }
            }
            // 一个空都没判分时不进入「已提交」：否则评分卡因 results 为空直接 return，
            // 正文输入区又因 isSubmitted 隐藏，页面变成无分数、无输入的死的状态。
            // 真实来源：时间预算到点且一个空都没填、cloze 为 null、判分异常被吞。
            if (results.isEmpty()) return@launch
            _checkResults.value = results
            _isSubmitted.value = true
            // 提交完成：AI 开启时自动生成训练分析（部分提交只是预览已答部分，不消耗一次分析）
            if (!partial) generateTrainingAnalysis()

            // 记录今天已学习（用于连续天数统计 + 智能提醒）。
            // 一个空都没判分时不算「今天学过」，也不入库、不写 FSRS：这种空记录会污染
            // 总次数 / 今日目标 / 日历热力图，而 ForgettingPredictor 还把 totalBlanks==0 当 100% 正确率。
            // 部分提交只保存进度、不落记录/FSRS：否则续练补完再交会写第二条记录并二次推进记忆状态。
            val graded = results.isNotEmpty()
            val persist = graded && !partial
            if (persist) ReminderPrefs.recordStudyToday()

            // 保存练习记录（仅包含已批改的）
            val recordRepo = RecordRepository.getInstance(
                getApplication<Application>().filesDir.resolve("records.json").absolutePath
            )
            // 连续相似度：逐空相似度均值（口径与练习页展示一致），供 FSRS 评级与实验
            val similarity = if (results.isEmpty()) 0f
                else results.values.map { it.similarity }.average().toFloat()
            val correctCount = results.values.count { it.result == AnswerChecker.Result.CORRECT }
            val rating = resolveRating(similarity, if (results.isNotEmpty()) correctCount.toFloat() / results.size else 0f)
            // 本次实际作答的句子在【全文】中的字符起始位置（未完成提交被跳过的空不进入）。
            // 存字符位置而非句子索引：段落模式下「子集内索引」与热力图的「全文索引」整体错位
            // （标题行在全文切句中独立成句）。锚点为空（尚未生成）时结果为空 → 热力图回退整篇统计。
            val anchors = _sentenceAnchors.value
            // 运行时一致性保护：锚点数必须等于该 cloze 的句子数，否则两者不同源。
            // 典型场景：从进度文件恢复的挖空来自上次的段落子集，而恢复后段落模式被重置为整篇，
            // 此时 sentenceIndex 是子集索引、锚点却是全文位置，硬套会指错句子。
            // 宁可放弃精确统计（回退整篇），也不能错标。
            val anchorsUsable = anchors.isNotEmpty() && when (mode) {
                BlancallMode.SENTENCE -> anchors.size == sentenceCloze?.sentences?.size
                BlancallMode.WORD -> anchors.size == wordCloze?.sentences?.size
                else -> false
            }
            // 空位 → 该空所属句子（effectiveContent 句子索引）；作答/错句两条统计共用
            val blankSentenceIndex: (Int) -> Int? = { blankIdx ->
                when (mode) {
                    BlancallMode.SENTENCE -> sentenceCloze?.blanks?.firstOrNull { it.index == blankIdx }?.sentenceIndex
                    BlancallMode.WORD -> wordCloze?.sentences?.indexOfFirst { s -> s.blanks.any { it == blankIdx } }
                        ?.takeIf { it >= 0 }
                    else -> null
                }
            }
            // 空白 → 判分当时的完整原句：错题本与「后来写对过没有」都以文字为锚，
            // 句索引只服务热力图的全文坐标。跨文/锚点不可用时句子文本仍可取到，
            // 因此这里刻意不跟 anchorsUsable 绑定。
            val blankSentenceText: (Int) -> String = { blankIdx ->
                when (mode) {
                    BlancallMode.SENTENCE -> sentenceCloze?.blanks
                        ?.firstOrNull { it.index == blankIdx }
                        ?.sentenceIndex
                        ?.let { sentenceCloze.sentences.getOrNull(it) }
                    BlancallMode.WORD -> wordCloze?.let { wc ->
                        val idx = wc.sentences.indexOfFirst { s -> s.blanks.any { it == blankIdx } }
                        if (idx >= 0) BlancallGenerator.originalWordSentence(wc, idx) else null
                    }
                    else -> null
                }.orEmpty()
            }
            val answeredSentenceStarts = if (!anchorsUsable || articleId <= 0L) emptyList()
            else results.keys.mapNotNull { blankIdx -> blankSentenceIndex(blankIdx)?.let { anchors.getOrNull(it) } }.distinct()
            // 空位 → 【全文切句】句子索引：取锚点（全文坐标）在全文切句起点表中的下标。
            // 只算一次，逐错落点与句级去重集合都从这张表出 —— 两处各换算一遍就会漂成两个口径。
            // 跨文会话不落（坐标仅对当次 mix 有效）。
            val blankToFullSentenceIndex: Map<Int, Int> =
                if (!anchorsUsable || articleId <= 0L) emptyMap()
                else withContext(Dispatchers.Default) {
                    val content = _article.value?.content.orEmpty()
                    val fullStarts = SentenceSplitter.splitWithPositions(content).map { it.startIndex }
                    results.keys.mapNotNull { blankIdx ->
                        val start = blankSentenceIndex(blankIdx)?.let { anchors.getOrNull(it) } ?: return@mapNotNull null
                        val idx = fullStarts.indexOf(start)
                        if (idx < 0) null else blankIdx to idx
                    }.toMap()
                }
            // 跨文练习：每个空都可能来自不同文章。逐空记下来源文章与原句在**那篇文章内**的索引，
            // 错题本才能按文章分组、重练时才能回到正确正文；混合坐标只对当次 mix 有效，不能外泄。
            val crossSources = _crossSourceInfo.value
            val crossSourceOfBlank: (Int) -> CrossTextReview.SourceInfo? = { blankIdx ->
                if (articleId > 0L) {
                    null
                } else {
                    blankSentenceIndex(blankIdx)?.let { mixedIdx -> crossSources.getOrNull(mixedIdx) }
                }
            }
            val blankOwnerArticleId: (Int) -> Long = { blankIdx ->
                crossSourceOfBlank(blankIdx)?.articleId ?: articleId
            }
            val blankSourceSentenceIndex: (Int) -> Int = { blankIdx ->
                crossSourceOfBlank(blankIdx)?.sentenceIndex
                    ?: blankToFullSentenceIndex[blankIdx]
                    ?: -1
            }
            val mistakes = results.entries
                .filter { it.value.result != AnswerChecker.Result.CORRECT }
                .map {
                    MistakeDetail(
                        it.key, it.value.correctAnswer, it.value.userAnswer, it.value.result.name,
                        blankSourceSentenceIndex(it.key),
                        // 逐空相似度一并留存：会话级均值继续给统计页用，这一份用来分「一笔之差」和「全错」
                        it.value.similarity,
                        blankSentenceText(it.key),
                        articleId = blankOwnerArticleId(it.key)
                    )
                }
            // 逐空全量结果（含答对）：错题本靠它区分「还在错」与「后来写对了」。
            // 只落已判分的空；partial 提交跳过的空不在 results 里，自然不会被误记成答对。
            val answeredBlanks = results.entries
                .sortedBy { it.key }
                .map {
                    AnsweredBlank(
                        blankIndex = it.key,
                        correctAnswer = it.value.correctAnswer,
                        userAnswer = it.value.userAnswer,
                        errorType = if (it.value.result == AnswerChecker.Result.CORRECT) "" else it.value.result.name,
                        sentenceIndex = blankSourceSentenceIndex(it.key),
                        sentenceText = blankSentenceText(it.key),
                        similarity = it.value.similarity,
                        articleId = blankOwnerArticleId(it.key)
                    )
                }
            // 本次答错的句子（去重集合）：由上面的逐错落点直接汇出，不再另走一遍锚点换算
            // 跨文练习的 sentenceIndex 是「来源文章内索引」，跨文章混合成一条集合没有意义，故不落。
            val mistakeSentenceIndices = if (articleId > 0L) {
                mistakes.map { it.sentenceIndex }.filter { it >= 0 }.distinct()
            } else {
                emptyList()
            }
            _dueCoverage.value = _dueCoverage.value?.let { current ->
                // 先汇总本次实际判分的句子，再与到期集合求交；逐句反复 firstOrNull 是 O(D×B²)。
                val assessedSentences = results.keys.mapNotNull(blankSentenceIndex).toSet()
                val assessed = dueSentenceIndices.count { it in assessedSentences }
                PracticeCoverage(current.dueTotal, assessed)
            }
            var savedRecordId = 0L
            try {
                // 接住返回值：错题墨迹旁路存档要用记录 id（见 saveWrongInk）
                val saved = if (persist) recordRepo.insert(
                    PracticeRecord(
                        articleId = articleId,
                        sourceArticleIds = if (articleId > 0L) emptyList()
                        else crossSources.map { it.articleId }.distinct(),
                        mode = mode.name,
                        totalBlanks = results.size,
                        correctCount = correctCount,
                        mistakes = mistakes,
                        duration = if (practiceStartTime > 0) System.currentTimeMillis() - practiceStartTime else 0L,
                        similarity = similarity,
                        rating = rating.value,
                        weakHints = _weakHintCount.value,
                        strongHints = _strongHintCount.value,
                        answeredSentenceStarts = answeredSentenceStarts,
                        mistakeSentenceIndices = mistakeSentenceIndices,
                        answeredBlanks = answeredBlanks
                    )
                ) else null
                savedRecordId = saved?.id ?: 0L
                saved?.let { saveWrongInk(it) }
            } catch (_: Exception) { /* 记录失败不影响主流程 */ }
            // 累计一次「完成一次练习」：赞赏邀请的门槛依据（见 ui/common/DonationInvite.kt）。
            // 只算真正完成并落库的提交（persist）；部分提交只是保存进度。
            // 计在这里而不是评分卡里：见 submitDictation 同一处的说明。
            if (persist) AppPrefs.noteDonationCompletion()
            val sessionSource = activeReviewSource.takeIf { it != ReviewSource.OTHER }
                ?: if (articleId > 0L) ReviewSource.SENTENCE_CLOZE else ReviewSource.CROSS_SENTENCE_CLOZE
            // 更新 FSRS 记忆状态（自适应调度）
            if (persist) updateFsrsState(articleId, rating, sessionSource, savedRecordId)
            // 逐句也进 FSRS 闭环：整场练习塌成一个文章级评级时，调度器永远不知道**哪句**生疏
            // （文章级 state 照旧写，这一遍是往同一个 store 的句子命名空间里加来源）。
            // 键 = s:<articleId>:<hash16>，与每日一句同一套口径，存储层与备份格式零改动。
            // 跨文会话没有文章级归属，但每一句都有来源文章：按来源写句子级状态，
            // 否则标签/多选发起的跨文复习会完全脱离记忆调度，成为一场只会计数的练习。
            if (persist) {
                val sentenceTexts = when (mode) {
                    BlancallMode.SENTENCE -> sentenceCloze?.sentences
                    // 必须用原文，不能用带 ___ 的展示文本：句级键在句子模式/句子卡/每日一句
                    // 都按原文计算，带占位符会为同一句生成第二份记忆状态。
                    BlancallMode.WORD -> wordCloze?.let { wc ->
                        wc.sentences.indices.map { BlancallGenerator.originalWordSentence(wc, it) }
                    }
                    else -> null
                }
                if (sentenceTexts != null) {
                    val perSentence = SentencePracticeRatings.bySentence(
                        results.mapValues { it.value.result }, blankSentenceIndex
                    )
                    // 强提示按句封顶：篇级 resolveRating 已有全局封顶，句级以前漏了，
                    // 于是同一场练习里篇级被压到 HARD、句级还能拿 GOOD/EASY。
                    val strongHintedSentences = strongHintedBlanks
                        .mapNotNull { blankSentenceIndex(it) }
                        .toSet()
                    val capped = perSentence.mapValues { (sentenceIdx, rating) ->
                        RatingPolicy.apply(
                            rating,
                            RatingPolicy.capFor(sessionSource, sentenceIdx in strongHintedSentences)
                        )
                    }
                    updateSentenceStates(
                        capped.mapNotNull { (sentenceIdx, rating) ->
                            val text = sentenceTexts.getOrNull(sentenceIdx) ?: return@mapNotNull null
                            val ownerId = if (articleId > 0L) {
                                articleId
                            } else {
                                crossSources.getOrNull(sentenceIdx)?.articleId ?: return@mapNotNull null
                            }
                            SentenceSelector.sentenceKey(ownerId, text) to rating
                        }.toMap(),
                        sessionSource,
                        savedRecordId,
                    )
                }
            }
            // 部分提交时保存练习进度；完整提交后清除进度文件。
            // 跨文练习（articleId=-1）不写进度：不同组合会互相覆盖且无法恢复，明确不支持续练
            if (partial && articleId > 0L) {
                savePracticeState(articleId, answers)
            } else {
                clearPracticeState(articleId)
            }
            // 桌面小组件的到期数立刻跟随本次提交（不等系统 15 分钟刷新）
            if (persist) {
                com.ilyskyo.blancall.widget.BlancallWidgetRefresh.request(getApplication())
            }
        }.also { it.invokeOnCompletion { _isSubmitting.value = false } }
    }

    /**
     * 错题墨迹落盘（错题回顾的旁路存档）：
     * - 只保留「答错空」的手写笔迹（与 mistakes 同口径），写入 `ink/<recordId>.json`；
     * - 每个空存的是它最后一次识别的快照（单批次），不是整场练习的笔迹历史；
     * - 落盘后清空缓冲 —— 「部分提交后再练再交」时第二条记录只包含新增墨迹；
     * - 任何失败只记日志（InkStore 内部兜底），绝不影响练习主流程。
     */
    private fun saveWrongInk(record: PracticeRecord) {
        val wrong = record.mistakes.map { it.blankIndex }.toSet()
        val blanks = inkBuffer.entries
            .filter { it.key in wrong }
            .map { BlankInk(it.key, listOf(it.value)) }
        inkBuffer.clear()
        if (blanks.isEmpty()) return
        try {
            val store = InkStore.getInstance(
                getApplication<Application>().filesDir.resolve("ink").absolutePath
            )
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    store.save(record.id, record.articleId, blanks)
                }
            }
        } catch (_: Exception) { /* 墨迹是展示性数据，失败静默 */ }
    }



    fun reset() {
        val content = _article.value?.content
        if (content.isNullOrBlank()) return
        // 重做即重新计时，避免 duration 包含上次练习的停顿时间
        practiceStartTime = System.currentTimeMillis()
        // 重做 = 新会话：错题墨迹缓冲作废（与 loadArticle 约定一致）
        inkBuffer.clear()
        // 重做：清除提示计时与统计、训练分析
        stopAllBlankHints()
        _weakHintCount.value = 0
        _strongHintCount.value = 0
        strongHintedBlanks.clear()
        ai.clearAnalysisState()
        // 自定义练习重做：按配置重建挖空，不走常规重生成；
        // 配置已不适用（文章被改短等）→ 解除锁定，落回常规重做
        activeCustomConfig?.let {
            if (applyCustomPractice(it.blanks, it.mode)) return
            activeCustomConfig = null
            _customConfigName.value = null
        }
        // AI 开启：按上次难度经 AI 重新挖空（反向默写仍在 AI 路径内走本地打散）
        if (ai.isAiAvailable()) {
            _isSubmitted.value = false
            _checkResults.value = emptyMap()
            _dictationCheckResult.value = null
            when (_mode.value) {
                BlancallMode.SENTENCE -> _sentenceAnswers.value = emptyMap()
                BlancallMode.WORD -> _wordAnswers.value = emptyMap()
                BlancallMode.REVERSE -> {
                    _sentenceAnswers.value = emptyMap()
                    _dictationInput.value = ""
                }
            }
            regenerateCurrentModeViaAi()
            return
        }
        val secs = _sections.value
        val scope = generationScope(content, secs)
        val effectiveContent = scope.content
        // 取消上一次的生成协程
        wordGenerateJob?.cancel()
        sentenceGenerateJob?.cancel()
        dictationGenerateJob?.cancel()
        val recordsSnapshot = articleRecords
        val strat = _strategy.value
        val classical = _classicalMode.value
        val job = viewModelScope.launch {
            var anchors: List<Int> = emptyList()
            try {
                when (_mode.value) {
                    BlancallMode.SENTENCE -> {
                        var result: BlancallGenerator.SentenceClozeResult? = null
                        withContext(Dispatchers.Default) {
                            val errorProfile = errorProfileFor(recordsSnapshot).rebasedForFocus()
                            result = BlancallGenerator.generateSentenceCloze(
                                effectiveContent, errorProfile = errorProfile, strategy = strat
                            )
                        }
                        _sentenceCloze.value = result
                        _totalBlanks.value = result?.blanks?.size ?: 0
                    }
                    BlancallMode.WORD -> {
                        var result: BlancallGenerator.WordClozeResult? = null
                        withContext(Dispatchers.Default) {
                            val errorProfile = errorProfileFor(recordsSnapshot).rebasedForFocus()
                            result = BlancallGenerator.generateWordCloze(
                                effectiveContent, count = _wordBlankCount.value,
                                errorProfile = errorProfile, strategy = strat, classicalMode = classical
                            )
                        }
                        _wordCloze.value = result
                        _totalBlanks.value = result?.blanks?.size ?: 0
                    }
                    BlancallMode.REVERSE -> {
                        var result: BlancallGenerator.DictationResult? = null
                        withContext(Dispatchers.Default) {
                            result = BlancallGenerator.generateDictation(effectiveContent)
                        }
                        _dictationResult.value = result
                        _totalBlanks.value = result?.clauses?.size ?: 0
                    }
                }
                // 锚点只依赖 content/effectiveContent，与模式无关，统一算一次
                anchors = withContext(Dispatchers.Default) {
                    buildSentenceAnchors(content, effectiveContent, scope.sections, scope.selected)
                }
            } catch (e: Exception) {
                // 协程被取消（重做过程中再次切换模式）时必须继续上抛，否则下方重置会覆盖新结果
                if (e is kotlinx.coroutines.CancellationException) throw e
                /* 重做失败保持旧值，避免崩溃 */
            }
            _sentenceAnchors.value = anchors
            _isSubmitted.value = false
            _checkResults.value = emptyMap()
            _dictationCheckResult.value = null
            // 清空当前模式的答案
            when (_mode.value) {
                BlancallMode.SENTENCE -> _sentenceAnswers.value = emptyMap()
                BlancallMode.WORD -> _wordAnswers.value = emptyMap()
                // 反向默写清空整段输入
                BlancallMode.REVERSE -> {
                    _sentenceAnswers.value = emptyMap()
                    _dictationInput.value = ""
                }
            }
        }
        // 记录当前模式的Job
        when (_mode.value) {
            BlancallMode.SENTENCE -> sentenceGenerateJob = job
            BlancallMode.WORD -> wordGenerateJob = job
            BlancallMode.REVERSE -> dictationGenerateJob = job
        }
    }
}
