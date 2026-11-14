// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.theme

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.ilyskyo.blancall.algorithm.FsrsEngine
import com.ilyskyo.blancall.ui.common.Motion
import com.ilyskyo.blancall.util.SecurePrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 应用偏好设置（SharedPreferences 持久化）
 */
object AppPrefs {
    private lateinit var prefs: SharedPreferences

    private val _autoIndentEnabledFlow = MutableStateFlow(true)
    /** 段落首行自动缩进开关（导入时给未缩进段落补两格；关闭后不再新增缩进） */
    val autoIndentEnabledFlow: StateFlow<Boolean> = _autoIndentEnabledFlow.asStateFlow()

    /** 主题色索引（0=靛蓝 … 5=石墨）：权威来源已迁到 [AppearanceStore]（要能被备份带走） */
    val accentColorFlow: StateFlow<Int> get() = AppearanceStore.accentColorFlow

    private val _subtitleFlow = MutableStateFlow("Fill the blank, recall the knowledge.")
    /** 首页副标题（默认品牌标语，可自定义） */
    val subtitleFlow: StateFlow<String> = _subtitleFlow.asStateFlow()

    /** 浅色模式米黄底色开关：权威来源已迁到 [AppearanceStore] */
    val lightBeigeBackgroundFlow: StateFlow<Boolean> get() = AppearanceStore.lightBeigeBackgroundFlow

    private val _navLiquidGlassFlow = MutableStateFlow(true)
    /** 底部导航栏液态玻璃开关：关闭后玻璃层隐藏，回退纯色底（性能/功耗优先） */
    val navLiquidGlassFlow: StateFlow<Boolean> = _navLiquidGlassFlow.asStateFlow()

    private val _practiceBackWarningDisabledFlow = MutableStateFlow(false)
    /** 练习页返回未保存提示：勾选「不再提示」后置 true，返回直接退出不弹窗 */
    val practiceBackWarningDisabledFlow: StateFlow<Boolean> = _practiceBackWarningDisabledFlow.asStateFlow()

    private val _reviewTemplateFlow = MutableStateFlow("standard")
    /** 复习模板 ID（sprint / standard / deep） */
    val reviewTemplateFlow: StateFlow<String> = _reviewTemplateFlow.asStateFlow()

    private val _hiddenArticleIdsFlow = MutableStateFlow<Set<Long>>(emptySet())
    /** 首页隐藏的文章 ID 集合（仅从首页"最近文章"移除，不从文章列表删除） */
    val hiddenArticleIdsFlow: StateFlow<Set<Long>> = _hiddenArticleIdsFlow.asStateFlow()

    // ── AI 学习助手 ──
    private val _aiEnabledFlow = MutableStateFlow(false)
    /** AI 功能总开关（关闭后所有 AI 入口隐藏） */
    val aiEnabledFlow: StateFlow<Boolean> = _aiEnabledFlow.asStateFlow()

    // ⚠️ 旧版单配置的 ai_base_url / ai_model / ai_api_key_enc 已由 AiConfigStore 接管
    // （见 data/ai/AiConfigStore，含旧值迁移逻辑）。这里**不再**保留 baseUrl/model 的
    // 读取入口 —— 否则有人会绕过多配置体系直接用旧字段，重新引入
    // 「界面上选了 A 模型、实际请求却用了 B」的那类错位。

    private val _aiHistoryEnabledFlow = MutableStateFlow(true)
    /**
     * 保存与 AI 的对话（开启后对话持久化到本机，可查看历史；关闭后不保存且首页 AI 入口隐藏）。
     * 默认**开启**：对话只落在本机 filesDir，默认关掉只会让用户看到永远空的「AI 历史」。
     */
    val aiHistoryEnabledFlow: StateFlow<Boolean> = _aiHistoryEnabledFlow.asStateFlow()

    private val _aiSearchEnabledFlow = MutableStateFlow(false)
    /** 联网搜索（开启后提问自动联网搜索核验，需配置 Tavily Key） */
    val aiSearchEnabledFlow: StateFlow<Boolean> = _aiSearchEnabledFlow.asStateFlow()

    private val _aiEquivalenceReviewFlow = MutableStateFlow(false)
    /** AI 等价复核（Pro 旁路，默认关）：训练分析生成前先复核同义表达；只影响分析输入，不改判分 */
    val aiEquivalenceReviewFlow: StateFlow<Boolean> = _aiEquivalenceReviewFlow.asStateFlow()

    private val _useAiClozeFlow = MutableStateFlow(true)
    /** 使用AI挖空：关闭后挖空走本地算法，但进入练习仍弹采集页（只采集挖空策略与段落选择） */
    val useAiClozeFlow: StateFlow<Boolean> = _useAiClozeFlow.asStateFlow()

    private val _aiAnalysisEnabledFlow = MutableStateFlow(true)
    /**
     * AI 训练分析：提交后自动生成训练分析。
     * 与 [useAiClozeFlow] 相互独立 —— 本地挖空同样可以分析；默认**开启**以延续既有行为。
     */
    val aiAnalysisEnabledFlow: StateFlow<Boolean> = _aiAnalysisEnabledFlow.asStateFlow()

    private val _useSimilarityRatingFlow = MutableStateFlow(true)
    /** 练习评级方式：true=默写相似度→四档（FSRS-6 默认）；false=旧正确率→四档（回退） */
    val useSimilarityRatingFlow: StateFlow<Boolean> = _useSimilarityRatingFlow.asStateFlow()

    private val _builtInLibraryKeysFlow = MutableStateFlow<Set<String>>(emptySet())
    /** 已启用的内置素材库 key 集合（如 "western"=西方思想）。非空时底部导航栏显示「素材库」入口；可扩展多个库 */
    val builtInLibraryKeysFlow: StateFlow<Set<String>> = _builtInLibraryKeysFlow.asStateFlow()

    private val _onboardingSeenFlow = MutableStateFlow(false)
    /** 首次使用引导页是否已看过（首启展示一次，之后可在设置里重看） */
    val onboardingSeenFlow: StateFlow<Boolean> = _onboardingSeenFlow.asStateFlow()

    private val _libraryDisclaimerSeenFlow = MutableStateFlow<Set<String>>(emptySet())
    /** 已看过「非官方内容免责提示」的素材库 id 集合（如 "gaokao"），每个库首次打开提示一次 */
    val libraryDisclaimerSeenFlow: StateFlow<Set<String>> = _libraryDisclaimerSeenFlow.asStateFlow()

    private val _pdfViewModeFlow = MutableStateFlow("text")
    /** PDF 预览视图模式：text=纯文本排版，image=原 PDF 图片渲染；跨篇目持久记忆 */
    val pdfViewModeFlow: StateFlow<String> = _pdfViewModeFlow.asStateFlow()

    /**
     * 触感强度：off / light / standard / strong，默认 standard。
     * 存字符串而不是枚举：本对象不依赖 ui 层类型（枚举在 ui.common.Haptics 里），
     * 也便于两版各自加同一条 key 时不必同步枚举定义。
     */
    private val _hapticLevelFlow = MutableStateFlow("standard")
    val hapticLevelFlow: StateFlow<String> = _hapticLevelFlow.asStateFlow()

    /** 保留错题手写墨迹（错题回顾）：默认开启；关闭后新练习不再存档，已存数据保留 */
    private val _keepInkEnabledFlow = MutableStateFlow(true)
    val keepInkEnabledFlow: StateFlow<Boolean> = _keepInkEnabledFlow.asStateFlow()

    private val _handwritingInputEnabledFlow = MutableStateFlow(false)
    /**
     * 作答输入方式：false=键盘输入（默认），true=手写输入。
     *
     * 用户明确要求「选了笔就一直用笔，直到自己切回键盘」——因此这是**跨页面、跨启动持久**的偏好，
     * 而不是每次进练习页都要重新点一次的一次性开关。切换入口是答题输入框**内部右下角**的
     * 「手写/键盘」按钮。
     */
    val handwritingInputEnabledFlow: StateFlow<Boolean> = _handwritingInputEnabledFlow.asStateFlow()

    private val _articleTagFilterFlow = MutableStateFlow<Set<Long>>(emptySet())
    /** 文章列表标签筛选：选中的标签 id 集合（空且 includeUntagged=false 时 = 不筛选「全部」） */
    val articleTagFilterFlow: StateFlow<Set<Long>> = _articleTagFilterFlow.asStateFlow()

    private val _articleTagIncludeUntaggedFlow = MutableStateFlow(false)
    /** 文章列表标签筛选：是否同时包含「未分类」（无标签）文章 */
    val articleTagIncludeUntaggedFlow: StateFlow<Boolean> = _articleTagIncludeUntaggedFlow.asStateFlow()

    private val _sentenceTagFilterFlow = MutableStateFlow<Set<Long>>(emptySet())
    /** 句子卡片抽句范围标签筛选：选中的标签 id 集合（空 = 标签维度不限） */
    val sentenceTagFilterFlow: StateFlow<Set<Long>> = _sentenceTagFilterFlow.asStateFlow()

    /**
     * 「句子卡片」回忆面是否挖空遮挡：true（默认）= 先只给每分句首字，揭晓后才看整句。
     * 关掉即整句直出 —— 那是「快速过一遍」的用法，与默认的「先回忆再自评」是两种节奏，
     * 所以它必须是用户可切换并可记住的选择，而不是写死的。
     */

    /**
     * 「字数提示」：在每个挖空旁标出这一空有几个字（句子挖空才有多字数，字词挖空恒为 1）。
     * 与 [hintContentEnabled] 是两个独立维度 —— 用户可能只想看长度、不想被喂字。
     */
    private val _hintLengthEnabledFlow = MutableStateFlow(true)
    val hintLengthEnabledFlow: StateFlow<Boolean> = _hintLengthEnabledFlow.asStateFlow()

    /**
     * 「内容提示」：超时后先淡显下一个字（弱）、再自动填入（强）。
     * 旧版只有一个总开关 `show_hints`，无法与字数提示分开；这里拆成独立项，两个维度可任意组合。
     */
    private val _hintContentEnabledFlow = MutableStateFlow(true)
    val hintContentEnabledFlow: StateFlow<Boolean> = _hintContentEnabledFlow.asStateFlow()

    /**
     * 「标点提示」：把空内被挖去的标点（逗号、顿号等）按原样显示，默认开。
     * 默认开的原因：空可能被挖成一大段（AI 句子挖空是整句挖），空内不给标点就连
     * 「这一空是一句还是五句」都看不出来，等于把断句也一起交给运气。
     * 标点不是要默写的字，照原样显示不泄露任何答案；想要更硬的难度可在提示设置里关掉。
     */
    private val _hintPunctuationEnabledFlow = MutableStateFlow(true)
    val hintPunctuationEnabledFlow: StateFlow<Boolean> = _hintPunctuationEnabledFlow.asStateFlow()

    /**
     * 已看过的「使用指引」key 集合（CoachMark 一次性提示）。
     * 用集合而不是一堆 boolean：每加一处引导不必再动一次 AppPrefs；
     * 设置页的「重新播放使用指引」就是把它清空。
     */
    private val _coachSeenFlow = MutableStateFlow<Set<String>>(emptySet())
    val coachSeenFlow: StateFlow<Set<String>> = _coachSeenFlow.asStateFlow()
    private val _sentenceClozeEnabledFlow = MutableStateFlow(true)
    val sentenceClozeEnabledFlow: StateFlow<Boolean> = _sentenceClozeEnabledFlow.asStateFlow()
    /**
     * 「首次见到的句子也遮挡」（默认关 = 新句先给全文认读）。
     * 只在 [sentenceClozeEnabled] 为真时有意义 —— 总开关关掉时本项不生效。
     */
    private val _sentenceClozeNewEnabledFlow = MutableStateFlow(false)
    val sentenceClozeNewEnabledFlow: StateFlow<Boolean> = _sentenceClozeNewEnabledFlow.asStateFlow()

    private val _sentenceArticleFilterFlow = MutableStateFlow<Set<Long>>(emptySet())
    /** 句子卡片抽句范围文章筛选：选中的文章 id 集合（空 = 文章维度不限；与标签维度组合见 resolveSentencePool） */
    val sentenceArticleFilterFlow: StateFlow<Set<Long>> = _sentenceArticleFilterFlow.asStateFlow()

    // ── 句子卡片的「点按翻页」动效（特性设置）──
    // 只作用于**点评级按钮换卡**那一下；上下滑动翻卡是手势本体，不可关也不可调 ——
    // 关掉它等于把「滑走一张」这件事本身去掉（见 SentenceCardScreen 的 dragY 那一套）。

    private val _sentenceTapExitEnabledFlow = MutableStateFlow(true)
    /** 点按评级换卡时是否播放「旧卡向上飞出」的动画；关 = 直接换成下一张 */
    val sentenceTapExitEnabledFlow: StateFlow<Boolean> = _sentenceTapExitEnabledFlow.asStateFlow()

    private val _sentenceTapExitSpeedFlow = MutableStateFlow(Motion.TAP_EXIT_DEFAULT_SPEED)
    /** 点按飞出速率：0f 最慢 … 1f 最快（映射见 Motion.cardTapExitSeconds） */
    val sentenceTapExitSpeedFlow: StateFlow<Float> = _sentenceTapExitSpeedFlow.asStateFlow()

    // ── 设置页布局：紧凑（概览 + 二级页）/ 完整（分区平铺）──
    // 存「紧凑」这个正向语义而不是「完整」：默认值必须与新装用户看到的一致，
    // 若存负向 key（默认 false = 紧凑），读代码的人会把 false 当成「没配置」而写反分支。
    // 不进备份：布局形态是设备上的界面偏好，换机后跟着数据走没有意义（AppPrefs 本身也不在备份包里）。
    private val _settingsCompactFlow = MutableStateFlow(true)
    val settingsCompactFlow: StateFlow<Boolean> = _settingsCompactFlow.asStateFlow()

    /** 是否已看过「双击标题可切换布局」的一次性引导（看过就不再出现） */
    private val _settingsLayoutHintSeenFlow = MutableStateFlow(false)
    val settingsLayoutHintSeenFlow: StateFlow<Boolean> = _settingsLayoutHintSeenFlow.asStateFlow()

    @SuppressLint("ApplySharedPref")
    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        _autoIndentEnabledFlow.value = prefs.getBoolean("auto_indent_enabled", true)
        _subtitleFlow.value = prefs.getString("subtitle", "Fill the blank, recall the knowledge.") ?: "Fill the blank, recall the knowledge."
        _navLiquidGlassFlow.value = prefs.getBoolean("nav_liquid_glass", true)
        _practiceBackWarningDisabledFlow.value = prefs.getBoolean("practice_back_warning_disabled", false)
        _reviewTemplateFlow.value = prefs.getString("review_template", "standard") ?: "standard"
        _hiddenArticleIdsFlow.value = prefs.getStringSet("hidden_articles", emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        _aiEnabledFlow.value = prefs.getBoolean("ai_enabled", false)
        _aiHistoryEnabledFlow.value = prefs.getBoolean("ai_history_enabled", true)
        _aiSearchEnabledFlow.value = prefs.getBoolean("ai_search_enabled", false)
        _aiEquivalenceReviewFlow.value = prefs.getBoolean("ai_equivalence_review", false)
        _useAiClozeFlow.value = prefs.getBoolean("use_ai_cloze", true)
        _aiAnalysisEnabledFlow.value = prefs.getBoolean("ai_analysis_enabled", true)
        _useSimilarityRatingFlow.value = prefs.getBoolean("use_similarity_rating", true)
        _builtInLibraryKeysFlow.value = prefs.getStringSet("built_in_library_keys", emptySet())?.toSet() ?: emptySet()
        _onboardingSeenFlow.value = prefs.getBoolean("onboarding_seen", false)
        _libraryDisclaimerSeenFlow.value = prefs.getStringSet("library_disclaimer_seen", emptySet())?.toSet() ?: emptySet()
        _pdfViewModeFlow.value = prefs.getString("pdf_view_mode", "text") ?: "text"
        _hapticLevelFlow.value = prefs.getString("haptic_level", "standard") ?: "standard"
        _settingsCompactFlow.value = prefs.getBoolean("settings_layout_compact", true)
        _settingsLayoutHintSeenFlow.value = prefs.getBoolean("settings_layout_hint_seen", false)
        _handwritingInputEnabledFlow.value = prefs.getBoolean("handwriting_input_enabled", false)
        _keepInkEnabledFlow.value = prefs.getBoolean("keep_ink_enabled", true)
        _articleTagFilterFlow.value = prefs.getStringSet("article_tag_filter", emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        _articleTagIncludeUntaggedFlow.value = prefs.getBoolean("article_tag_include_untagged", false)
        _sentenceTagFilterFlow.value = prefs.getStringSet("sentence_tag_filter", emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        _sentenceArticleFilterFlow.value = prefs.getStringSet("sentence_article_filter", emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        _sentenceClozeEnabledFlow.value = prefs.getBoolean("sentence_cloze_enabled", true)
        _sentenceClozeNewEnabledFlow.value = prefs.getBoolean("sentence_cloze_new_enabled", false)
        _sentenceTapExitEnabledFlow.value = prefs.getBoolean("sentence_tap_exit_enabled", true)
        _sentenceTapExitSpeedFlow.value =
            prefs.getFloat("sentence_tap_exit_speed", Motion.TAP_EXIT_DEFAULT_SPEED).coerceIn(0f, 1f)
        _hintLengthEnabledFlow.value = prefs.getBoolean("hint_length_enabled", true)
        _hintContentEnabledFlow.value = prefs.getBoolean("hint_content_enabled", true)
        _hintPunctuationEnabledFlow.value = prefs.getBoolean("hint_punctuation_enabled", true)
        _coachSeenFlow.value = prefs.getStringSet("coach_seen", emptySet()) ?: emptySet()
        _readingFontFlow.value = prefs.getFloat("reading_font", 17f).coerceIn(14f, 36f)
        _readingLineHeightFlow.value = prefs.getFloat("reading_line_height", 2.0f).coerceIn(1.4f, 2.4f)
        _readingBgModeFlow.value = prefs.getInt("reading_bg_mode", 0)
        _readingLayoutModeFlow.value = prefs.getInt("reading_layout_mode", 0).coerceIn(0, 1)
        _readingFontFamilyFlow.value = prefs.getInt("reading_font_family", 0).coerceIn(0, 3)
        // 阅读字体 id（"0".."3"=预设；绝对路径=系统字体；"imp:x"=导入字体）。
        // 首次升级迁移：旧版仅有 reading_font_family，将其转换为等价 fontId 保留用户选择。
        if (!prefs.contains("reading_font_id")) {
            _readingFontIdFlow.value = prefs.getInt("reading_font_family", 0).coerceIn(0, 3).toString()
        } else {
            _readingFontIdFlow.value = prefs.getString("reading_font_id", "0") ?: "0"
        }
        _readingFontWeightFlow.value = prefs.getInt("reading_font_weight", 400).coerceIn(300, 900)
        _readingOcclusionEnabledFlow.value = prefs.getBoolean("reading_occlusion_enabled", false)
        _readingOcclusionModeFlow.value =
            prefs.getString("reading_occlusion_mode", "long")?.takeIf { it in setOf("long", "short", "mixed", "custom") } ?: "long"
        _readingOcclusionColorFlow.value = prefs.getInt("reading_occlusion_color", 0).coerceIn(0, 5)
        _readingOcclusionCustomConfigIdFlow.value = prefs.getLong("reading_occlusion_custom_config_id", -1L)
    }

    /** 段落首行自动缩进开关 */
    var autoIndentEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("auto_indent_enabled", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("auto_indent_enabled", value) }
                _autoIndentEnabledFlow.value = value
            }
        }

    var accentColorIndex: Int
        get() = AppearanceStore.state.value.accentIndex
        set(value) { AppearanceStore.setAccentIndex(value) }

    var subtitle: String
        get() = if (::prefs.isInitialized) prefs.getString("subtitle", "Fill the blank, recall the knowledge.") ?: "Fill the blank, recall the knowledge." else "Fill the blank, recall the knowledge."
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putString("subtitle", value) }
                _subtitleFlow.value = value
            }
        }

    /**
     * 「句子卡片」是否开启挖空遮挡（默认开）。
     * 这是用户对**记忆方式**的长期偏好，必须被记住且随时可改。
     */
    var sentenceClozeEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("sentence_cloze_enabled", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("sentence_cloze_enabled", value) }
                _sentenceClozeEnabledFlow.value = value
            }
        }

    /**
     * 首次见到的句子（从没评过级的新句）是否也遮挡，默认关。
     * 关 = 新句先给全文（输入），遮 = 连新句也先考一次（Anki 式正反面）。
     */
    var sentenceClozeNewEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("sentence_cloze_new_enabled", false) else false
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("sentence_cloze_new_enabled", value) }
                _sentenceClozeNewEnabledFlow.value = value
            }
        }

    /**
     * 点按评级换卡时是否播放「旧卡向上飞出」的动画。
     * 只影响点击 → 不影响上下滑动翻卡（那是手势本体，没有开关）。
     */
    var sentenceTapExitEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("sentence_tap_exit_enabled", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("sentence_tap_exit_enabled", value) }
                _sentenceTapExitEnabledFlow.value = value
            }
        }

    /** 点按飞出速率读数（0f 最慢 … 1f 最快）；落盘请用 [previewSentenceTapExitSpeed] + [flushSentenceTapExitSpeed] */
    val sentenceTapExitSpeed: Float
        get() = if (::prefs.isInitialized) _sentenceTapExitSpeedFlow.value else Motion.TAP_EXIT_DEFAULT_SPEED

    /**
     * 拖动中只改内存：每帧落盘会把 UI 卡住（AtomicFiles 每次 fsync + rename），
     * 与 [AppearanceStore.preview] 同一套纪律。松手时调 [flushSentenceTapExitSpeed]。
     */
    fun previewSentenceTapExitSpeed(speed: Float) {
        _sentenceTapExitSpeedFlow.value = speed.coerceIn(0f, 1f)
    }

    /** 把拖动期间的速率写回磁盘（只在 onValueChangeFinished 调一次） */
    fun flushSentenceTapExitSpeed() {
        if (!::prefs.isInitialized) return
        prefs.edit { putFloat("sentence_tap_exit_speed", _sentenceTapExitSpeedFlow.value.coerceIn(0f, 1f)) }
    }

    /** 挖空旁是否标出字数 */
    var hintLengthEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("hint_length_enabled", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("hint_length_enabled", value) }
                _hintLengthEnabledFlow.value = value
            }
        }

    /** 超时是否给内容提示（淡显 → 自动填字） */
    var hintContentEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("hint_content_enabled", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("hint_content_enabled", value) }
                _hintContentEnabledFlow.value = value
            }
        }

    /** 空内被挖去的标点是否按原样显示（默认开） */
    var hintPunctuationEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("hint_punctuation_enabled", true) else false
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("hint_punctuation_enabled", value) }
                _hintPunctuationEnabledFlow.value = value
            }
        }

    /** 标记某条使用指引已看过 */
    fun markCoachSeen(key: String) {
        if (!::prefs.isInitialized) return
        val next = _coachSeenFlow.value + key
        prefs.edit { putStringSet("coach_seen", next) }
        _coachSeenFlow.value = next
    }

    /** 单条重播：把某条指引重新标为未看过，供「使用引导」逐条现场演示 */
    fun unmarkCoachSeen(key: String) {
        if (!::prefs.isInitialized) return
        if (key !in _coachSeenFlow.value) return
        val next = _coachSeenFlow.value - key
        prefs.edit { putStringSet("coach_seen", next) }
        _coachSeenFlow.value = next
    }

    /** 「重新播放使用指引」：清空已看记录，下次进入各页会重新演示 */
    fun resetCoachMarks() {
        if (!::prefs.isInitialized) return
        prefs.edit { putStringSet("coach_seen", emptySet()) }
        _coachSeenFlow.value = emptySet()
    }

    /**
     * 浅色模式米黄底色开关（深色模式始终纯黑）。
     *
     * ⚠️ 已迁至 [AppearanceStore]（要能被一键备份带走），这里保留转发只为不打断旧调用点。
     */
    var lightBeigeBackgroundEnabled: Boolean
        get() = AppearanceStore.state.value.beigeBackground
        set(value) { AppearanceStore.update { it.copy(beigeBackground = value) } }

    /** 底部导航栏液态玻璃开关（关闭后回退纯色底） */
    var navLiquidGlassEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("nav_liquid_glass", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("nav_liquid_glass", value) }
                _navLiquidGlassFlow.value = value
            }
        }

    /** 练习页返回未保存提示开关（勾选「不再提示」后 true：返回直接退出） */
    var practiceBackWarningDisabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("practice_back_warning_disabled", false) else false
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("practice_back_warning_disabled", value) }
                _practiceBackWarningDisabledFlow.value = value
            }
        }

    var reviewTemplateId: String
        get() = if (::prefs.isInitialized) prefs.getString("review_template", "standard") ?: "standard" else "standard"
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putString("review_template", value) }
                _reviewTemplateFlow.value = value
                // 同步 FSRS 目标留存率（「复习频率」设置 = FSRS 复习强度）
                FsrsEngine.configure(FsrsEngine.DEFAULT_PARAMS, FsrsEngine.retentionForTemplate(value))
            }
        }

    /** 将文章加入首页隐藏列表（仅从首页"最近文章"移除，不从文章列表删除） */
    fun hideArticleFromHome(id: Long) {
        if (::prefs.isInitialized) {
            val current = _hiddenArticleIdsFlow.value
            if (id !in current) {
                val updated = current + id
                prefs.edit { putStringSet("hidden_articles", updated.map { it.toString() }.toSet()) }
                _hiddenArticleIdsFlow.value = updated
            }
        }
    }

    /**
     * 上次已提示「学习数据」弹窗时的累计练习次数（-1 = 尚未建立基线）。
     * 首页学习数据弹窗只在**做完一次新练习**后弹，故需要一条跨进程的基线：
     * 冷启动时记录是异步读盘的，先见空列表再变真实值，只看次数会把历史练习误判成「刚做完」。
     */
    fun statsPopupBaseline(): Int =
        if (::prefs.isInitialized) prefs.getInt("stats_popup_baseline", -1) else -1

    /** 记录「学习数据」弹窗基线（见 [statsPopupBaseline]） */
    fun setStatsPopupBaseline(practices: Int) {
        if (::prefs.isInitialized) prefs.edit { putInt("stats_popup_baseline", practices) }
    }

    // ── 赞赏邀请（完成态轻入口，见 ui/common/DonationInvite.kt）──

    /**
     * 累计「完成一次挖空练习 / 走完一轮句子卡」的次数。
     * 赞赏邀请的门槛依据：不足 5 次说明用户还没验证过产品价值，此时请求只会消耗信任
     * （KC/Mak/Ofek：价值低时「用后付费」的效应会逆转）。
     */
    val donationCompletionCount: Int
        get() = if (::prefs.isInitialized) prefs.getInt("donation_completion_count", 0) else 0

    /** 累计一次完成事件。只由评分卡与句子卡完成页调用，避免任何一处重复计数。 */
    fun noteDonationCompletion() {
        if (::prefs.isInitialized) {
            prefs.edit { putInt("donation_completion_count", donationCompletionCount + 1) }
        }
    }

    /** 赞赏邀请上次出现的时刻（0 = 从未出现）。既是冷却锚点，也是跨位置的去重锁。 */
    var donationInviteShownAt: Long
        get() = if (::prefs.isInitialized) prefs.getLong("donation_invite_shown_at", 0L) else 0L
        set(value) {
            if (::prefs.isInitialized) prefs.edit { putLong("donation_invite_shown_at", value) }
        }

    /** 用户点过「不再提示」——此后任何位置都不再出现邀请，且不再累加展示次数。 */
    var donationInviteDismissed: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("donation_invite_dismissed", false) else false
        set(value) {
            if (::prefs.isInitialized) prefs.edit { putBoolean("donation_invite_dismissed", value) }
        }

    // ── AI 学习助手 ──

    var aiEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("ai_enabled", false) else false
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("ai_enabled", value) }
                _aiEnabledFlow.value = value
            }
        }

    var aiEquivalenceReview: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("ai_equivalence_review", false) else false
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("ai_equivalence_review", value) }
                _aiEquivalenceReviewFlow.value = value
            }
        }

    var useAiCloze: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("use_ai_cloze", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("use_ai_cloze", value) }
                _useAiClozeFlow.value = value
            }
        }

    /** AI 训练分析开关（默认开；只影响分析，不影响挖空来源） */
    var aiAnalysisEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("ai_analysis_enabled", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("ai_analysis_enabled", value) }
                _aiAnalysisEnabledFlow.value = value
            }
        }

    /** 保存与 AI 的对话开关（默认开；用户显式关掉才不落盘） */
    var aiHistoryEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("ai_history_enabled", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("ai_history_enabled", value) }
                _aiHistoryEnabledFlow.value = value
            }
        }

    /** 联网搜索开关 */
    var aiSearchEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("ai_search_enabled", false) else false
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("ai_search_enabled", value) }
                _aiSearchEnabledFlow.value = value
            }
        }

    /** 练习评级方式开关：相似度→四档（默认）/ 正确率→四档（回退旧行为） */
    var useSimilarityRating: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("use_similarity_rating", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("use_similarity_rating", value) }
                _useSimilarityRatingFlow.value = value
            }
        }

    /** 判断某个内置素材库是否已启用（如 "western"=西方思想） */
    fun isLibraryEnabled(key: String): Boolean =
        if (::prefs.isInitialized) prefs.getStringSet("built_in_library_keys", emptySet())?.contains(key) == true else false

    /** 启用/禁用某个内置素材库；空集合表示未启用任何库，底部「素材库」入口随之隐藏 */
    fun setLibraryEnabled(key: String, enabled: Boolean) {
        if (!::prefs.isInitialized) return
        val set = (prefs.getStringSet("built_in_library_keys", emptySet()) ?: emptySet()).toMutableSet()
        if (enabled) set.add(key) else set.remove(key)
        prefs.edit { putStringSet("built_in_library_keys", set) }
        _builtInLibraryKeysFlow.value = set.toSet()
    }

    /** 首次使用引导页是否已看过；首启展示一次后置为 true，之后可从设置里重看 */
    var onboardingSeen: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("onboarding_seen", false) else false
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("onboarding_seen", value) }
                _onboardingSeenFlow.value = value
            }
        }

    /** 某个素材库是否已看过「非官方内容免责提示」（如 "gaokao"） */
    fun isDisclaimerSeen(libId: String): Boolean =
        if (::prefs.isInitialized) prefs.getStringSet("library_disclaimer_seen", emptySet())?.contains(libId) == true else false

    /** 标记某个素材库已看过免责提示（之后不再弹） */
    fun markDisclaimerSeen(libId: String) {
        if (!::prefs.isInitialized) return
        val set = (prefs.getStringSet("library_disclaimer_seen", emptySet()) ?: emptySet()).toMutableSet()
        set.add(libId)
        prefs.edit { putStringSet("library_disclaimer_seen", set) }
        _libraryDisclaimerSeenFlow.value = set.toSet()
    }

    /** 设置 PDF 预览视图模式（text=纯文本排版 / image=原 PDF 图片渲染），跨篇目持久记忆 */
    fun setPdfViewMode(mode: String) {
        if (!::prefs.isInitialized) return
        prefs.edit { putString("pdf_view_mode", mode) }
        _pdfViewModeFlow.value = mode
    }

    /** 设置触感强度：off / light / standard / strong（枚举定义在 ui.common.Haptics） */
    fun setHapticLevel(level: String) {
        if (!::prefs.isInitialized) return
        prefs.edit { putString("haptic_level", level) }
        _hapticLevelFlow.value = level
    }

    /** 当前 PDF 预览视图模式（text=纯文本排版 / image=原 PDF 图片渲染） */
    fun pdfViewMode(): String = _pdfViewModeFlow.value

    /**
     * 设置页是否用紧凑布局：true=概览 + 二级页，false=全部分区平铺（旧观感）。
     * 切换入口有两个：标题栏右侧的自绘胶囊（主入口，可被读屏发现）、双击标题（专家捷径）。
     */
    var settingsCompact: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("settings_layout_compact", true) else true
        set(value) {
            if (::prefs.isInitialized) prefs.edit { putBoolean("settings_layout_compact", value) }
            _settingsCompactFlow.value = value
        }

    /** 记下「已看过布局切换提示」；只在用户主动关掉提示卡时调用 */
    fun markSettingsLayoutHintSeen() {
        if (::prefs.isInitialized) prefs.edit { putBoolean("settings_layout_hint_seen", true) }
        _settingsLayoutHintSeenFlow.value = true
    }

    /**
     * 作答输入方式（跨页面／跨启动持久）：true=手写输入，false=键盘输入。
     * 见 [handwritingInputEnabledFlow] 的说明——用户要求「选了笔就一直用笔」。
     */
    var handwritingInputEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("handwriting_input_enabled", false) else false
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("handwriting_input_enabled", value) }
                _handwritingInputEnabledFlow.value = value
            }
        }

    /** 保留错题手写墨迹（错题回顾）：默认开启 */
    var keepInkEnabled: Boolean
        get() = if (::prefs.isInitialized) prefs.getBoolean("keep_ink_enabled", true) else true
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("keep_ink_enabled", value) }
                _keepInkEnabledFlow.value = value
            }
        }

    /**
     * 设置文章列表标签筛选（[selectedTagIds] 空且 [includeUntagged] = false 时表示「全部」）。
     * 以字符串存 Long 集合（SP StringSet），读取容错解析（非法项丢弃）。
     */
    fun setArticleTagFilter(selectedTagIds: Set<Long>, includeUntagged: Boolean) {
        if (!::prefs.isInitialized) return
        prefs.edit {
            putStringSet("article_tag_filter", selectedTagIds.map { it.toString() }.toSet())
            putBoolean("article_tag_include_untagged", includeUntagged)
        }
        _articleTagFilterFlow.value = selectedTagIds
        _articleTagIncludeUntaggedFlow.value = includeUntagged
    }

    /** 设置句子卡片抽句范围标签筛选（空集 = 标签维度不限） */
    fun setSentenceTagFilter(selectedTagIds: Set<Long>) {
        if (!::prefs.isInitialized) return
        prefs.edit { putStringSet("sentence_tag_filter", selectedTagIds.map { it.toString() }.toSet()) }
        _sentenceTagFilterFlow.value = selectedTagIds
    }

    /** 设置句子卡片抽句范围文章筛选（空集 = 文章维度不限） */
    fun setSentenceArticleFilter(selectedArticleIds: Set<Long>) {
        if (!::prefs.isInitialized) return
        prefs.edit { putStringSet("sentence_article_filter", selectedArticleIds.map { it.toString() }.toSet()) }
        _sentenceArticleFilterFlow.value = selectedArticleIds
    }

    // ── 沉浸阅读模式设置 ──

    /** 阅读字号(px) */
    var readingFont: Float
        get() = if (::prefs.isInitialized) _readingFontFlow.value else 17f
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putFloat("reading_font", value.coerceIn(14f, 36f)) }
                _readingFontFlow.value = value.coerceIn(14f, 36f)
            }
        }

    /** 阅读行距（行高倍数） */
    var readingLineHeight: Float
        get() = if (::prefs.isInitialized) _readingLineHeightFlow.value else 2.0f
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putFloat("reading_line_height", value.coerceIn(1.4f, 2.4f)) }
                _readingLineHeightFlow.value = value.coerceIn(1.4f, 2.4f)
            }
        }

    /** 阅读背景模式：0=跟随主题 1=米白 2=纯白（深色模式永远纯黑） */
    var readingBgMode: Int
        get() = if (::prefs.isInitialized) _readingBgModeFlow.value else 0
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putInt("reading_bg_mode", value.coerceIn(0, 2)) }
                _readingBgModeFlow.value = value.coerceIn(0, 2)
            }
        }

    /** 阅读布局模式：0=整篇滚动 1=章节翻页 */
    var readingLayoutMode: Int
        get() = if (::prefs.isInitialized) _readingLayoutModeFlow.value else 0
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putInt("reading_layout_mode", value.coerceIn(0, 1)) }
                _readingLayoutModeFlow.value = value.coerceIn(0, 1)
            }
        }

    /** 阅读字体：0=系统默认 1=宋体(Serif) 2=黑体(SansSerif) 3=等宽(Monospace) */
    var readingFontFamily: Int
        get() = if (::prefs.isInitialized) _readingFontFamilyFlow.value else 0
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putInt("reading_font_family", value.coerceIn(0, 3)) }
                _readingFontFamilyFlow.value = value.coerceIn(0, 3)
            }
        }

    /** 阅读字体 id：预设("0".."3") / 系统字体绝对路径 / 导入字体("imp:文件名")，作为字体选择的唯一权威来源 */
    var readingFontId: String
        get() = if (::prefs.isInitialized) _readingFontIdFlow.value else "0"
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putString("reading_font_id", value) }
                _readingFontIdFlow.value = value
            }
        }

    /** 阅读字重（300/400/500/700） */
    var readingFontWeight: Int
        get() = if (::prefs.isInitialized) _readingFontWeightFlow.value else 400
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putInt("reading_font_weight", value) }
                _readingFontWeightFlow.value = value
            }
        }

    /** 是否启用阅读背诵遮挡 */
    var readingOcclusionEnabled: Boolean
        get() = if (::prefs.isInitialized) _readingOcclusionEnabledFlow.value else false
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putBoolean("reading_occlusion_enabled", value) }
                _readingOcclusionEnabledFlow.value = value
            }
        }

    /** 阅读遮挡粒度：long=长遮挡（复句一整块遮住）/ short=短遮挡（字词级遮难字）/ mixed=混合（逐句随机长/短）/ custom=自定义配置 */
    var readingOcclusionMode: String
        get() = if (::prefs.isInitialized) _readingOcclusionModeFlow.value else "long"
        set(value) {
            val v = if (value in setOf("long", "short", "mixed", "custom")) value else "long"
            if (::prefs.isInitialized) {
                prefs.edit { putString("reading_occlusion_mode", v) }
                _readingOcclusionModeFlow.value = v
            }
        }

    /** 阅读遮挡挡片颜色索引（0-5 马卡龙淡色，默认 0=樱花粉） */
    var readingOcclusionColor: Int
        get() = if (::prefs.isInitialized) prefs.getInt("reading_occlusion_color", 0) else 0
        set(value) {
            val v = value.coerceIn(0, 5)
            if (::prefs.isInitialized) {
                prefs.edit { putInt("reading_occlusion_color", v) }
                _readingOcclusionColorFlow.value = v
            }
        }

    /** 当前使用的自定义遮挡配置 id（配合 readingOcclusionMode == "custom"；-1 = 未选择） */
    var readingOcclusionCustomConfigId: Long
        get() = if (::prefs.isInitialized) _readingOcclusionCustomConfigIdFlow.value else -1L
        set(value) {
            if (::prefs.isInitialized) {
                prefs.edit { putLong("reading_occlusion_custom_config_id", value) }
                _readingOcclusionCustomConfigIdFlow.value = value
            }
        }

    /**
     * 搜索服务 API Key（Tavily）：与 AI Key 相同，经 Keystore AES/GCM 加密存储，
     * 解密失败自动清空由用户重新配置。
     */
    var aiSearchApiKey: String
        get() {
            if (!::prefs.isInitialized) return ""
            val enc = prefs.getString("ai_search_api_key_enc", "") ?: return ""
            if (enc.isBlank()) return ""
            return SecurePrefs.decrypt(enc) ?: run {
                prefs.edit { remove("ai_search_api_key_enc") }
                ""
            }
        }
        set(value) {
            if (::prefs.isInitialized) {
                if (value.isBlank()) {
                    prefs.edit { remove("ai_search_api_key_enc") }
                } else {
                    val enc = SecurePrefs.encrypt(value)
                    if (enc != null) {
                        prefs.edit { putString("ai_search_api_key_enc", enc) }
                    } else {
                        prefs.edit { remove("ai_search_api_key_enc") }
                    }
                }
            }
        }

    // ── 沉浸阅读模式 ──

    private val _readingFontFlow = MutableStateFlow(17f)
    /** 阅读字号(px)，14~24 可调 */
    val readingFontFlow: StateFlow<Float> = _readingFontFlow.asStateFlow()

    private val _readingLineHeightFlow = MutableStateFlow(2.0f)
    /** 阅读行距（行高倍数，1.4~2.4） */
    val readingLineHeightFlow: StateFlow<Float> = _readingLineHeightFlow.asStateFlow()

    private val _readingBgModeFlow = MutableStateFlow(0)
    /** 阅读背景模式：0=跟随主题 1=米白纸张 2=纯白（深色模式永远纯黑） */
    val readingBgModeFlow: StateFlow<Int> = _readingBgModeFlow.asStateFlow()

    private val _readingLayoutModeFlow = MutableStateFlow(0)
    /** 阅读布局模式：0=整篇滚动 1=章节翻页 */
    val readingLayoutModeFlow: StateFlow<Int> = _readingLayoutModeFlow.asStateFlow()

    private val _readingFontFamilyFlow = MutableStateFlow(0)
    /** 阅读字体：0=系统默认 1=宋体 2=黑体 3=等宽 */
    val readingFontFamilyFlow: StateFlow<Int> = _readingFontFamilyFlow.asStateFlow()

    private val _readingFontIdFlow = MutableStateFlow("0")
    /** 阅读字体 id（预设/系统字体路径/导入字体），字体选择唯一权威来源 */
    val readingFontIdFlow: StateFlow<String> = _readingFontIdFlow.asStateFlow()

    private val _readingFontWeightFlow = MutableStateFlow(400)
    /** 阅读字重：霞鹜文楷为 300/400/500 三个真实字重，其余字体为 400/700 两档 */
    val readingFontWeightFlow: StateFlow<Int> = _readingFontWeightFlow.asStateFlow()

    private val _readingOcclusionEnabledFlow = MutableStateFlow(false)
    /** 是否启用阅读背诵遮挡 */
    val readingOcclusionEnabledFlow: StateFlow<Boolean> = _readingOcclusionEnabledFlow.asStateFlow()

    private val _readingOcclusionModeFlow = MutableStateFlow("long")
    /** 阅读遮挡粒度：long=长遮挡（复句一整块遮住）/ short=短遮挡（字词级遮难字）/ mixed=混合（逐句随机长/短） */
    val readingOcclusionModeFlow: StateFlow<String> = _readingOcclusionModeFlow.asStateFlow()

    private val _readingOcclusionColorFlow = MutableStateFlow(0)
    /** 阅读遮挡挡片颜色索引（0-5 马卡龙淡色） */
    val readingOcclusionColorFlow: StateFlow<Int> = _readingOcclusionColorFlow.asStateFlow()

    private val _readingOcclusionCustomConfigIdFlow = MutableStateFlow(-1L)
    /** 当前使用的自定义遮挡配置 id（配合 readingOcclusionMode == "custom"；-1 = 未选择） */
    val readingOcclusionCustomConfigIdFlow: StateFlow<Long> = _readingOcclusionCustomConfigIdFlow.asStateFlow()

    /** 文章阅读位置（0~1 全文进度），按字符比例存储，字号变化后仍可定位 */
    fun getReadingPos(articleId: Long): Float =
        if (::prefs.isInitialized) prefs.getFloat("reading_pos_$articleId", 0f) else 0f

    /** 保存文章阅读位置（0~1 全文进度） */
    fun setReadingPos(articleId: Long, fraction: Float) {
        if (::prefs.isInitialized) {
            prefs.edit { putFloat("reading_pos_$articleId", fraction.coerceIn(0f, 1f)) }
        }
    }

    /** 文章累计阅读秒数（跨次进入累计） */
    fun getReadingSeconds(articleId: Long): Long =
        if (::prefs.isInitialized) prefs.getLong("reading_sec_$articleId", 0L) else 0L

    /** 追加文章阅读秒数 */
    fun addReadingSeconds(articleId: Long, seconds: Long) {
        if (::prefs.isInitialized && seconds > 0) {
            prefs.edit { putLong("reading_sec_$articleId", getReadingSeconds(articleId) + seconds) }
        }
    }

    /**
     * 删除某篇文章的阅读位置与累计时长（删除文章/文章 id 即将复用时调用）。
     *
     * 这两个键不带级联清理就会永久留在 SharedPreferences 里；文章 id 又是
     * `maxId + 1` 重算的，删掉最大 id 后新建文章会继承旧进度，看起来像「打开就跳到中间」。
     */
    fun clearArticleReadingState(articleId: Long) {
        if (!::prefs.isInitialized) return
        prefs.edit {
            remove("reading_pos_$articleId")
            remove("reading_sec_$articleId")
        }
    }

    // ── 个人阅读速度（剩余时间估算的依据）──
    // 存"速度 + 样本量"而不是只存速度：样本量决定这个速度值有多可信（UI 要据此
    // 区分「默认值」与「按你的阅读记录」），也是下次融合新样本时的权重依据。
    // 这三项属于设备侧行为统计，不进一键备份的固定清单（备份里带的是学习数据本身）。

    /** 个人阅读速度（标准字/分钟）；<= 0 = 尚未校准，调用方落到 350 默认值 */
    fun getReadingSpeedCpm(): Float =
        if (::prefs.isInitialized) prefs.getFloat("reading_speed_cpm", 0f) else 0f

    /** 累计有效阅读秒数（只统计"正在读"的时间） */
    fun getReadingSpeedSampleSeconds(): Long =
        if (::prefs.isInitialized) prefs.getLong("reading_speed_sample_sec", 0L) else 0L

    /** 累计已读标准字数 */
    fun getReadingSpeedSampleChars(): Float =
        if (::prefs.isInitialized) prefs.getFloat("reading_speed_sample_chars", 0f) else 0f

    /** 写回融合后的速度与累计样本量 */
    fun setReadingSpeed(cpm: Float, sampleSeconds: Long, sampleChars: Float) {
        if (!::prefs.isInitialized) return
        prefs.edit {
            putFloat("reading_speed_cpm", cpm.coerceAtLeast(0f))
            putLong("reading_speed_sample_sec", sampleSeconds.coerceAtLeast(0L))
            putFloat("reading_speed_sample_chars", sampleChars.coerceAtLeast(0f))
        }
    }

    /** 重置阅读速度统计（回到默认速度，样本清零） */
    fun resetReadingSpeed() {
        if (!::prefs.isInitialized) return
        prefs.edit {
            remove("reading_speed_cpm")
            remove("reading_speed_sample_sec")
            remove("reading_speed_sample_chars")
        }
    }
}
