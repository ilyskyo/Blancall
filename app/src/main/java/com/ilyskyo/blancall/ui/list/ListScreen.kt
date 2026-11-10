// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.list

import com.ilyskyo.blancall.ui.common.CoachMark
import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import com.ilyskyo.blancall.ui.common.CoachShape
import com.ilyskyo.blancall.ui.common.coachAnchor
import com.ilyskyo.blancall.ui.common.rememberCoachAnchor
import com.ilyskyo.blancall.ui.common.MotionFade
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.activity.compose.PredictiveBackHandler

import android.util.Log
import android.widget.Toast
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.Composable
import com.ilyskyo.blancall.ui.common.BlancallAlertDialog
import com.ilyskyo.blancall.ui.common.animateListItem
import com.ilyskyo.blancall.ui.common.heroElement
import com.ilyskyo.blancall.ui.common.Motion
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import com.ilyskyo.blancall.ui.common.AmbientBackground
import com.ilyskyo.blancall.ui.common.AppIcon
import com.ilyskyo.blancall.ui.common.AppIconKind
import com.ilyskyo.blancall.ui.common.AutoHideNavBarOnFlag
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ilyskyo.blancall.algorithm.EbbinghausScheduler
import com.ilyskyo.blancall.algorithm.BlancallGenerator
import com.ilyskyo.blancall.algorithm.ExamPaper
import com.ilyskyo.blancall.algorithm.PdfExporter
import com.ilyskyo.blancall.algorithm.ReviewTemplate
import com.ilyskyo.blancall.algorithm.TagOps
import com.ilyskyo.blancall.data.model.Article
import com.ilyskyo.blancall.data.repository.FsrsStateStore
import com.ilyskyo.blancall.data.repository.RecordRepository
import com.ilyskyo.blancall.data.repository.TagStore
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.common.DeleteConfirmDialog
import com.ilyskyo.blancall.ui.common.GlassButton
import com.ilyskyo.blancall.ui.common.GlassCard
import com.ilyskyo.blancall.ui.common.GlassDropdownMenu
import com.ilyskyo.blancall.ui.common.GlassMenuItem
import com.ilyskyo.blancall.ui.common.GridMaxWidth
import com.ilyskyo.blancall.ui.common.LocalIsLargeScreen
import com.ilyskyo.blancall.ui.common.NavBarAutoHide
import com.ilyskyo.blancall.ui.common.StateSwap
import com.ilyskyo.blancall.ui.common.TagChipRow
import com.ilyskyo.blancall.ui.common.TagChipUi
import com.ilyskyo.blancall.ui.common.TagDot
import com.ilyskyo.blancall.ui.common.rememberAutoHideNavBarOnScroll
import com.ilyskyo.blancall.ui.common.toChipUis
import com.ilyskyo.blancall.ui.common.pressClick
import com.ilyskyo.blancall.ui.practice.AdaptiveModePicker
import com.ilyskyo.blancall.ui.practice.PickerSelection
import com.ilyskyo.blancall.ui.tag.TagPickerSheet
import com.ilyskyo.blancall.ui.theme.AppPrefs
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape
import com.ilyskyo.blancall.ui.viewmodel.ArticleViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ListScreen(navController: NavController, onBack: (() -> Unit)? = null) {
    // 「长按文章进多选」的锚点：整片列表区
    val listAnchor = rememberCoachAnchor()
    // 根 tab 的「返回＝退出应用」只在 AppNavigation 注册一处（见那边的 BackHandler）。
    // 这里曾经也有一份，旧版走 OnBackPressedDispatcher 时重复注册无害；
    // activity 1.13 起 BackHandler 改投 NavigationEventDispatcher（与 NavHost 同一套），
    // 多注册一份会改变手势/返回的响应顺序，转场中途还可能抢在 NavHost 前面直接 finish。
    val articleViewModel: ArticleViewModel = viewModel()
    // AI 功能开关（关闭时隐藏 AI 入口）
    val aiEnabled by AppPrefs.aiEnabledFlow.collectAsState()
    val articles by articleViewModel.articles.collectAsState()
    // 文章列表按"新添加在前"排列：创建时间倒序，同时间按 id 倒序（id 单调递增，兜底旧数据无 createdAt）
    val sortedArticles = remember(articles) {
        articles.sortedWith(
            compareByDescending<Article> { it.createdAt }.thenByDescending { it.id }
        )
    }
    val context = LocalContext.current
    // Toast 在点击回调里取不到组合上下文：文案先在组合期备好
    val noArticlesToExportMsg = stringResource(com.ilyskyo.blancall.R.string.no_articles_to_export)
    val recordRepo = remember { RecordRepository.getInstance(context.filesDir.resolve("records.json").absolutePath) }
    val allRecords by recordRepo.records.collectAsState()

    // ── 性能埋点（排查进入列表卡顿）：测量组合耗时与各数据流到达时刻 ──
    val perfTag = "ListPerf"
    val perfStart = remember { System.currentTimeMillis() }
    LaunchedEffect(Unit) {
        Log.d(perfTag, "first frame done in ${(System.currentTimeMillis() - perfStart)}ms | articles=${articles.size} records=${allRecords.size}")
    }
    LaunchedEffect(articles) {
        if (articles.isNotEmpty()) Log.d(perfTag, "articles arrived size=${articles.size} t=${(System.currentTimeMillis() - perfStart)}ms")
    }
    LaunchedEffect(allRecords) {
        if (allRecords.isNotEmpty()) Log.d(perfTag, "records arrived size=${allRecords.size} t=${(System.currentTimeMillis() - perfStart)}ms")
    }
    // 预建 文章ID→练习记录 映射，避免每个 ArticleCard 内重复 O(N×M) 过滤
    val recordsByArticle = remember(allRecords) {
        allRecords.groupBy { it.articleId }
    }
    // FSRS 记忆状态（自适应调度；无状态文章回退模板间隔）
    val fsrsStore = remember {
        FsrsStateStore.getInstance(context.filesDir.resolve("fsrs_state.json").absolutePath)
    }
    // FSRS 状态后台加载：首帧先渲染（无状态=未开始），加载完成后刷新，避免进入列表时同步读文件卡顿
    var fsrsStates by remember { mutableStateOf(fsrsStore.allStates()) }
    var pausedArticleIds by remember { mutableStateOf(fsrsStore.pausedArticleIds()) }
    // 计划成员表（v3）：还没练过但已加入计划的文章，角标要显示「待开始」而不是空白
    var enrolledIds by remember { mutableStateOf(fsrsStore.enrolledIds()) }
    val fsrsRevision by fsrsStore.revision.collectAsState()
    LaunchedEffect(fsrsRevision) {
        fsrsStore.awaitLoaded()
        fsrsStates = fsrsStore.allStates()
        pausedArticleIds = fsrsStore.pausedArticleIds()
        enrolledIds = fsrsStore.enrolledIds()
    }
    // 列表逐篇的复习状态也要看用户选的复习计划：与首页同一条映射、同一个参数（ReviewTemplate.fromId），
    // 否则会出现「统计页说今天到期、列表说已完成」这种两屏互相打脸。
    val reviewTemplateId by AppPrefs.reviewTemplateFlow.collectAsState()
    val reviewTemplate = remember(reviewTemplateId) { ReviewTemplate.fromId(reviewTemplateId) }
    // 预计算每篇文章复习状态，避免 Lazy 列表逐项组合时重复对记录排序（记录多的文章尤甚）。
    // 放到 Default 线程计算：千篇文章 × 逐篇排序在组合期主线程会拖慢进入列表；
    // 初值空表只影响首帧的一瞬，数据到达后列表自动刷新。
    val reviewStatusByArticle by produceState<Map<Long, EbbinghausScheduler.ReviewStatus>>(
        initialValue = emptyMap(),
        recordsByArticle, fsrsStates, reviewTemplate, pausedArticleIds, enrolledIds,
    ) {
        value = withContext(Dispatchers.Default) {
            sortedArticles.associate { article ->
                article.id to EbbinghausScheduler.getReviewStatus(
                    fsrsStates[article.id],
                    recordsByArticle[article.id] ?: emptyList(),
                    reviewTemplate,
                    paused = article.id in pausedArticleIds,
                    inPlan = article.id in enrolledIds,
                )
            }
        }
    }
    var deleteTarget by remember { mutableStateOf<Article?>(null) }
    var deleteTargets by remember { mutableStateOf<List<Article>>(emptyList()) }
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    // 跨文复习多选模式（F7）
    var crossSelectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }

    // 长按进多选 = 「长按操作」：自动收起悬浮底部导航栏 —— 多选操作栏（删除/打标签/跨文复习）
    // 紧贴屏幕底部，导航栏还在时按钮会落进它的覆盖区、点不到（真机反馈）。
    // 退出多选（完成后 / 取消 / 返回手势）自动恢复；页面销毁时自动兜底释放。
    // ⚠️ 必须用 AutoHideNavBarOnFlag（flag 快照配对）：手写 DisposableEffect 在 onDispose
    // 读委托状态会读到已复位的 false、漏释放 ⇒ 底栏不再恢复（见 NavBarAutoHide 文档）。
    AutoHideNavBarOnFlag(NavBarAutoHide.KEY_LIST_MULTI_SELECT, crossSelectMode)
    // 滚动驱动的导航栏自动收起：内容前进（手指上滑）时导航栏让位、回滚时恢复 ——
    // 列表因此不再需要为导航栏预留底部留白（见 NavBarAutoHide 文档）
    val navBarScrollConn = rememberAutoHideNavBarOnScroll()
    // 模式选择弹窗
    var showModePicker by remember { mutableStateOf(false) }
    var pendingPracticeArticleId by remember { mutableLongStateOf(0L) }
    var practiceButtonRect by remember { mutableStateOf(Rect.Zero) }
    var showExportDialog by remember { mutableStateOf(false) }
    // 导出对话框的预选文章（多选态快捷导出用；空 = 不预选）
    var exportPreselectIds by remember { mutableStateOf(setOf<Long>()) }
    val scope = rememberCoroutineScope()
    // AI 历史入口是否出现在顶栏：除 AI 总开关外，还要开启「保存与 AI 的对话」
    val aiHistoryEnabled by AppPrefs.aiHistoryEnabledFlow.collectAsState()

    // ── 文章标签：筛选 / 卡片徽标 / 批量打标签 ──
    val tagStore = remember { TagStore.getInstance(context.filesDir) }
    val tagData by tagStore.data.collectAsState()
    // 首次进入 priming：IO 读盘 → 发布 StateFlow（跨页面改动即时反映）
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { tagStore.snapshot() } }
    val selectedTagIds by AppPrefs.articleTagFilterFlow.collectAsState()
    val includeUntagged by AppPrefs.articleTagIncludeUntaggedFlow.collectAsState()
    // 与现有标签对账：已删除标签的筛选 id 仅本次视图忽略（不强制写回）
    val validTagFilter = remember(selectedTagIds, tagData) {
        selectedTagIds.filterTo(mutableSetOf()) { id -> tagData.tags.any { it.id == id } }
    }
    val chipTagsByArticle = remember(tagData) {
        TagOps.tagsByArticle(tagData).mapValues { (_, list) -> list.toChipUis() }
    }
    // 标签筛选结果（并集 +「未分类」；无筛选条件时原样返回）
    val filteredArticles = remember(sortedArticles, tagData, validTagFilter, includeUntagged) {
        TagOps.filterArticles(sortedArticles, tagData, validTagFilter, includeUntagged)
    }
    // 批量打标签面板的目标文章（非空即显示面板）
    var tagPickTargets by remember { mutableStateOf<List<Article>>(emptyList()) }

    // 退出多选模式时清空选择
    fun exitCrossSelect() {
        crossSelectMode = false
        selectedIds = emptySet()
    }

    // 筛选变更统一入口：多选模式下先退出多选（避免"选中了看不见的文章"）
    fun applyTagFilter(nextSelected: Set<Long>, nextUntagged: Boolean) {
        AppPrefs.setArticleTagFilter(nextSelected, nextUntagged)
        if (crossSelectMode) exitCrossSelect()
    }

    // 多选返回手势的跟手进度。用 Animatable 而不是丢弃进度：
    // 改造前 `progress.collect { }` 是空 body —— 手势照样被这个 handler 抢走，
    // 于是 nav 自带的跟手 pop 也不播、这里又没有任何视觉反馈，
    // 用户看到的就是「滑了，但什么都没发生」。
    val crossBackProgress = remember { Animatable(0f) }
    // 多选模式下拦截返回手势（侧滑/系统返回）：先退出多选回到文章列表，
    // 而非直接返回上一页；返回手势就是取消多选的唯一方式
    PredictiveBackHandler(enabled = crossSelectMode) { progress ->
        try {
            progress.collect { crossBackProgress.snapTo(it.progress) }
            // 手势完成 → 退出多选
            crossBackProgress.snapTo(0f)
            exitCrossSelect()
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 手势取消 → 操作条弹簧回位，多选状态保持
            scope.launch {
                crossBackProgress.animateTo(0f, Motion.gestureRecover())
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            // 系统导航条（手势条/三键）让位：多选操作栏紧贴屏幕底部，
            // 不能落进系统栏区域（导航栏自动收起后，此处就是真正的屏幕底）
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        // 氛围光斑背景（与首页统一玻璃语言）
        AmbientBackground()
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 大屏放宽上限：原先固定 600dp 上限在平板上会白白浪费一半横向空间，
                // 卡片网格本就可以多列铺开。窄屏仍由 max 上限自然约束（<600dp 时等于铺满）。
                .widthIn(max = if (LocalIsLargeScreen) GridMaxWidth else 600.dp)
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp)
        ) {
        CoachMark(
            coachKey = "list_long_press_multi",
            anchor = listAnchor,
            title = stringResource(com.ilyskyo.blancall.R.string.coach_list_long_title),
            body = stringResource(com.ilyskyo.blancall.R.string.coach_list_long_body),
            shape = CoachShape.Card,
            enabled = !crossSelectMode && filteredArticles.isNotEmpty(),
        )
        // 底部导航固定启用：ListScreen 作为底部导航 tab，无返回键（切 home 即返回）
        // 标题严格保持原字号与单行；右侧动作按优先级保留，放不下的自动收进最右侧「⋯」。
        ListHeader(
            title = if (crossSelectMode) {
                stringResource(com.ilyskyo.blancall.R.string.selected_count, selectedIds.size)
            } else {
                stringResource(com.ilyskyo.blancall.R.string.nav_articles)
            },
            selecting = crossSelectMode,
            normalActions = listOfNotNull(
                // 搜索是内容页的高频动作：优先级最高，窄屏也保留在栏上。
                ListHeaderAction(
                    key = "search",
                    label = stringResource(com.ilyskyo.blancall.R.string.search),
                    priority = 0,
                    icon = AppIconKind.SearchHint,
                ) { navController.navigate("search") },
                ListHeaderAction(
                    key = "import",
                    label = stringResource(com.ilyskyo.blancall.R.string.import_action),
                    priority = 1,
                ) { navController.navigate("import") },
                ListHeaderAction(
                    key = "export",
                    label = stringResource(com.ilyskyo.blancall.R.string.export_action),
                    priority = 2,
                ) {
                    if (articles.isEmpty()) {
                        Toast.makeText(context, noArticlesToExportMsg, Toast.LENGTH_SHORT).show()
                    } else {
                        exportPreselectIds = emptySet()
                        showExportDialog = true
                    }
                },
                // AI 历史记录入口（启用 AI 且开启「保存与 AI 的对话」时显示）；
                // 使用频率最低，优先级排在最后，窄屏最先被收进「⋯」。
                if (aiEnabled && aiHistoryEnabled) {
                    ListHeaderAction(
                        key = "ai_history",
                        label = stringResource(com.ilyskyo.blancall.R.string.ai_chat_records),
                        priority = 3,
                    ) { navController.navigate("ai_history") }
                } else null,
            ),
            selectActions = listOf(
                ListHeaderAction(
                    key = "select_all",
                    label = stringResource(
                        if (selectedIds.size == articles.size) com.ilyskyo.blancall.R.string.deselect_all
                        else com.ilyskyo.blancall.R.string.select_all
                    ),
                    priority = 0,
                ) {
                    selectedIds = if (selectedIds.size == filteredArticles.size) emptySet()
                    else filteredArticles.map { it.id }.toSet()
                },
                // 导出：多选态直接把选中的文章带进导出对话框（选多篇 = 组卷）
                ListHeaderAction(
                    key = "export_selected",
                    label = stringResource(com.ilyskyo.blancall.R.string.export_action),
                    priority = 1,
                    enabled = selectedIds.isNotEmpty(),
                ) {
                    if (selectedIds.isNotEmpty()) {
                        exportPreselectIds = selectedIds
                        showExportDialog = true
                    }
                },
            ),
        )

        Spacer(modifier = Modifier.height(20.dp))

        // ── 标签筛选行（有标签时出现）：全部 / 各标签 / 未分类；多选 = 并集 ──
        if (tagData.tags.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = validTagFilter.isEmpty() && !includeUntagged,
                        onClick = { applyTagFilter(emptySet(), false) },
                        label = { Text(stringResource(com.ilyskyo.blancall.R.string.filter_all)) },
                    )
                }
                items(tagData.tags, key = { "tag_${it.id}" }) { tag ->
                    FilterChip(
                        selected = tag.id in validTagFilter,
                        modifier = animateListItem(),
                        onClick = {
                            val next = validTagFilter.toMutableSet()
                            if (!next.add(tag.id)) next.remove(tag.id)
                            applyTagFilter(next, includeUntagged)
                        },
                        label = { Text(tag.name) },
                        leadingIcon = { TagDot(tag = TagChipUi(tag.name, tag.color), size = 8.dp) },
                    )
                }
                item {
                    FilterChip(
                        selected = includeUntagged,
                        onClick = { applyTagFilter(validTagFilter, !includeUntagged) },
                        label = { Text(stringResource(com.ilyskyo.blancall.R.string.uncategorized)) },
                    )
                }
            }
        }

        // 空态 ⇄ 筛选无结果 ⇄ 列表三块内容原先各自换 subtree，切换时整块硬切
        StateSwap(
            targetState = when {
                articles.isEmpty() -> 0
                filteredArticles.isEmpty() -> 1
                else -> 2
            },
            label = "listEmptySwap",
            modifier = Modifier.weight(1f),
        ) {
            when (it) {
                0 -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AppIcon(
                            kind = AppIconKind.Inbox,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(com.ilyskyo.blancall.R.string.no_articles),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { navController.navigate("import") },
                            shape = SmoothRoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(com.ilyskyo.blancall.R.string.import_first_article))
                        }
                    }
                }
                // 筛选后无结果：给出清除入口（避免"文章凭空消失"的困惑）
                1 -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(com.ilyskyo.blancall.R.string.no_articles_in_filter),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(onClick = { applyTagFilter(emptySet(), false) }) {
                            Text(stringResource(com.ilyskyo.blancall.R.string.clear_filter))
                        }
                    }
                }
                2 -> {
                    // 列数按窗口档位自适应（与底栏/侧栏同一 M3 边界 600dp）：
                    // 手机（<600dp）单列 —— 双列时卡片过窄、标题不易读；平板（≥600dp，含横屏）双列。
                    // ⚠️ 旧实现 gridColumnsFor(width, 260f) 内部 coerceIn(2, 6) 把下限锁死为 2 列，
                    // 手机也排成双列、标题被截断（真机反馈）；该函数下限已放通到 1 列（见 Adaptive.kt）。
                    val gridColumns = if (LocalIsLargeScreen) 2 else 1
                    if (gridColumns > 1) {
                        // 双列用**交错网格**（每列独立纵向流式）而非等高行网格：
                        // 标题超长的卡片会完整撑高（标题不截断，见 ArticleCard 的硬性要求），
                        // 等高行网格下同行较矮卡的正常槽位会因该行被撑高而露出大块空白
                        //（真机反馈「超长标题卡之后莫名空一块」）。交错网格下每张卡紧跟本列
                        // 上一张继续排列，空白完全消除；卡片尺寸（内容自适应）、间距（10dp）
                        // 与阅读顺序均保持不变。
                        LazyVerticalStaggeredGrid(
                            modifier = Modifier.fillMaxWidth().weight(1f).nestedScroll(navBarScrollConn),
                            columns = StaggeredGridCells.Fixed(gridColumns),
                            verticalItemSpacing = 10.dp,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 12.dp)
                        ) {
                        staggeredItems(filteredArticles, key = { it.id }, contentType = { "article" }) { article ->
                            ArticleCard(
                                article = article,
                                // 筛选/删除/多选都会整体增删行：入场、换位、退场统一由 animateListItem 管
                                // （单列 LazyColumn 与双列交错网格共用同一组 spec）
                                modifier = animateListItem().then(
                                    // 首篇锚点：长按多选的指引圈只圈第一篇（圈整块列表等于没圈）
                                    if (article.id == filteredArticles.firstOrNull()?.id) Modifier.coachAnchor(listAnchor) else Modifier
                                ),
                                tags = chipTagsByArticle[article.id].orEmpty(),
                                onTagClick = { tagId -> navController.navigate("tag/$tagId") },
                                dateFormat = dateFormat,
                                reviewStatus = reviewStatusByArticle[article.id]
                                    ?: EbbinghausScheduler.ReviewStatus.NOT_STARTED,
                                    onClick = {
                                        if (crossSelectMode) {
                                            selectedIds = if (article.id in selectedIds)
                                                selectedIds - article.id
                                            else selectedIds + article.id
                                        } else {
                                            navController.navigate("reader/${article.id}")
                                        }
                                    },
                                    onLongClick = {
                                        if (!crossSelectMode) {
                                            crossSelectMode = true
                                            selectedIds = setOf(article.id)
                                        } else {
                                            selectedIds = if (article.id in selectedIds)
                                                selectedIds - article.id
                                            else selectedIds + article.id
                                        }
                                    },
                                    onPractice = {
                                            pendingPracticeArticleId = article.id
                                            showModePicker = true
                                        },
                                    showCheckbox = crossSelectMode,
                                    isSelected = article.id in selectedIds,
                                    practiceModifier = if (article.id == pendingPracticeArticleId) Modifier.onGloballyPositioned { coords ->
                                        val pos = coords.positionInWindow()
                                        practiceButtonRect = Rect(pos.x, pos.y, pos.x + coords.size.width, pos.y + coords.size.height)
                                    } else Modifier
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f).nestedScroll(navBarScrollConn),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            // 底部只需呼吸留白：导航栏改为「滚动/长按自动收起」，滚到底时已让位，
                            // 不再需要 120dp 的避让留白（用户要求：取消一切为导航栏预留的底距）
                            contentPadding = PaddingValues(bottom = 12.dp)
                        ) {
                        items(filteredArticles, key = { it.id }, contentType = { "article" }) { article ->
                            ArticleCard(
                                article = article,
                                // 筛选/删除/多选都会整体增删行：入场、换位、退场统一由 animateListItem 管
                                // （单列 LazyColumn 与双列交错网格共用同一组 spec）
                                modifier = animateListItem().then(
                                    // 首篇锚点：长按多选的指引圈只圈第一篇（圈整块列表等于没圈）
                                    if (article.id == filteredArticles.firstOrNull()?.id) Modifier.coachAnchor(listAnchor) else Modifier
                                ),
                                tags = chipTagsByArticle[article.id].orEmpty(),
                                onTagClick = { tagId -> navController.navigate("tag/$tagId") },
                                dateFormat = dateFormat,
                                reviewStatus = reviewStatusByArticle[article.id]
                                    ?: EbbinghausScheduler.ReviewStatus.NOT_STARTED,
                                    onClick = {
                                        if (crossSelectMode) {
                                            selectedIds = if (article.id in selectedIds)
                                                selectedIds - article.id
                                            else selectedIds + article.id
                                        } else {
                                            navController.navigate("reader/${article.id}")
                                        }
                                    },
                                    onLongClick = {
                                        if (!crossSelectMode) {
                                            crossSelectMode = true
                                            selectedIds = setOf(article.id)
                                        } else {
                                            selectedIds = if (article.id in selectedIds)
                                                selectedIds - article.id
                                            else selectedIds + article.id
                                        }
                                    },
                                    onPractice = {
                                            pendingPracticeArticleId = article.id
                                            showModePicker = true
                                        },
                                    showCheckbox = crossSelectMode,
                                    isSelected = article.id in selectedIds,
                                    practiceModifier = if (article.id == pendingPracticeArticleId) Modifier.onGloballyPositioned { coords ->
                                        val pos = coords.positionInWindow()
                                        practiceButtonRect = Rect(pos.x, pos.y, pos.x + coords.size.width, pos.y + coords.size.height)
                                    } else Modifier
                                )
                            }
                        }
                    }
                }
            }
        }

        // 多选模式底部操作栏：删除选中 + 跨文复习（≥2篇）+ 取消
        // 多选操作条原来是整块凭空出现、同帧把列表高度顶掉。AnimatedVisibility 的内容本身
        // 就是一个 ColumnScope，所以 Spacer + Row 两根可以原样留着不用包。
        // 淡入走补间、位移走弹簧（词表：alpha=tween、位移=弹簧），滑入用 sheet 那一档，
        // 与所有底部弹层的语言一致；退出同样播，不再「啪」地消失。
        AnimatedVisibility(
            visible = crossSelectMode,
            enter = fadeIn(MotionFade.alpha(MotionFade.enter)) +
                slideInVertically(Motion.sheetSlide()) { it },
            exit = fadeOut(MotionFade.alpha(MotionFade.exit)) +
                slideOutVertically(Motion.sheetSlide()) { it },
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // 返回手势进行中：操作条随进度下沉并淡出，读作「被手势收走」；
                    // 松手回位由 crossBackProgress 的弹簧负责（见上方 handler）。
                    .graphicsLayer {
                        val p = crossBackProgress.value
                        alpha = 1f - p
                        translationY = p * size.height * 0.6f
                    },
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 删除选中（数量由「已选 N 篇」标题与确认弹窗展示；按钮文案保持 4 字居中——
                // 原「删除选中（N）」超宽被裁切、视觉偏左）
                OutlinedButton(
                    onClick = {
                        // 批量删除：收集选中文章后弹出确认
                        deleteTargets = articles.filter { it.id in selectedIds }
                    },
                    modifier = Modifier.weight(1f),
                    shape = SmoothRoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    enabled = selectedIds.isNotEmpty(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                ) {
                    AdaptiveButtonLabel(stringResource(com.ilyskyo.blancall.R.string.delete_selected))
                }
                // 打标签（批量绑定；≥1 篇可用）
                OutlinedButton(
                    onClick = { tagPickTargets = articles.filter { it.id in selectedIds } },
                    modifier = Modifier.weight(1f),
                    shape = SmoothRoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    enabled = selectedIds.isNotEmpty()
                ) {
                    AdaptiveButtonLabel(stringResource(com.ilyskyo.blancall.R.string.add_tags))
                }
                // 发给 AI（启用 AI 功能时显示，≥1 篇即可）
                if (aiEnabled && selectedIds.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            val ids = selectedIds.joinToString(",")
                            exitCrossSelect()
                            navController.navigate("ai?ids=$ids")
                        },
                        modifier = Modifier.weight(1f),
                        shape = SmoothRoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        AdaptiveButtonLabel(stringResource(com.ilyskyo.blancall.R.string.ai_send_to))
                    }
                }
                // 跨文复习（≥2篇时显示）
                if (selectedIds.size >= 2) {
                    Button(
                        onClick = {
                            val ids = selectedIds.joinToString(",")
                            exitCrossSelect()
                            navController.navigate("cross/$ids")
                        },
                        modifier = Modifier.weight(1f),
                        shape = SmoothRoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        AdaptiveButtonLabel(stringResource(com.ilyskyo.blancall.R.string.cross_review))
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // 批量打标签面板：完成 → 应用并退出多选；取消 → 保留多选与选择
    AnimatedOverlayPresence(visible = tagPickTargets.isNotEmpty()) {
        TagPickerSheet(
            targets = tagPickTargets,
            onDismiss = { tagPickTargets = emptyList() },
            onApplied = {
                tagPickTargets = emptyList()
                exitCrossSelect()
            },
        )
    }

    // 删除确认对话框（引用公共组件）
    AnimatedOverlayPresence(target = deleteTarget) { target ->
        DeleteConfirmDialog(
            title = stringResource(com.ilyskyo.blancall.R.string.confirm_delete_title),
            message = stringResource(com.ilyskyo.blancall.R.string.delete_article_confirm, target.title),
            onConfirm = {
                articleViewModel.deleteArticle(target)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null }
        )
    }

    // 批量删除确认对话框
    AnimatedOverlayPresence(target = deleteTargets.takeIf { it.isNotEmpty() }) { targets ->
        BlancallAlertDialog(
            onDismissRequest = { deleteTargets = emptyList() },
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.confirm_delete_title)) },
            text = {
                Text(pluralStringResource(com.ilyskyo.blancall.R.plurals.delete_articles_confirm, targets.size, targets.size))
            },
            confirmButton = {
                TextButton(onClick = {
                    articleViewModel.deleteArticles(targets)
                    deleteTargets = emptyList()
                    exitCrossSelect()
                }) { Text(stringResource(com.ilyskyo.blancall.R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargets = emptyList() }) { Text(stringResource(com.ilyskyo.blancall.R.string.cancel)) }
            }
        )
    }

    // 导出 / 出卷面板（同一入口：选 1 篇 = 单篇导出，选多篇 = 组卷）
    AnimatedOverlayPresence(visible = showExportDialog) {
        ExportPdfSheet(
            articles = articles,
            preselectIds = exportPreselectIds,
            onDismiss = { showExportDialog = false },
            onExport = { selected, asCloze, maxBlanksPerArticle, includeAnswers ->
                // 先收起面板（宿主会等退场播完再移除）；导出本身在协程里继续
                showExportDialog = false
                scope.launch {
                    exportPaperPdf(
                        context = context,
                        articles = selected,
                        asCloze = asCloze,
                        maxBlanksPerArticle = maxBlanksPerArticle,
                        includeAnswers = includeAnswers,
                    )
                }
            },
        )
    }

    // 模式选择弹窗：常驻组件，内部状态控制显隐，保证退场动画完整播放
    AdaptiveModePicker(
        visible = showModePicker,
        anchorRect = practiceButtonRect,
        onDismiss = { showModePicker = false },
        onModeSelected = { sel ->
            showModePicker = false
            if (pendingPracticeArticleId > 0) {
                when (sel) {
                    is PickerSelection.Base ->
                        navController.navigate("practice/${pendingPracticeArticleId}?mode=${sel.mode.name}")
                    PickerSelection.Custom ->
                        navController.navigate("custom_cloze_list/${pendingPracticeArticleId}?pick=true")
                }
            }
        }
    )
    }
}

@Composable
private fun ArticleCard(
    article: Article,
    /** 列表项动效（`animateListItem`）由调用方传入并挂在卡片根上 —— 少一层包装节点 */
    modifier: Modifier = Modifier,
    /** 已绑定标签（卡片左上角徽标；最多 2 枚 + 「+N」） */
    tags: List<TagChipUi> = emptyList(),
    onTagClick: ((Long) -> Unit)? = null,
    dateFormat: SimpleDateFormat,
    reviewStatus: EbbinghausScheduler.ReviewStatus = EbbinghausScheduler.ReviewStatus.NOT_STARTED,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onPractice: () -> Unit,
    showCheckbox: Boolean = false,
    isSelected: Boolean = false,
    practiceModifier: Modifier = Modifier
) {
    val statusText = when (val s = reviewStatus) {
        is EbbinghausScheduler.ReviewStatus.NOT_STARTED -> null
        // 已加入计划、还没练：不能是空白（首页和任务流都已经把它当今天的任务了）
        is EbbinghausScheduler.ReviewStatus.PLANNED ->
            stringResource(com.ilyskyo.blancall.R.string.plan_todo) to MaterialTheme.colorScheme.secondary
        is EbbinghausScheduler.ReviewStatus.DUE -> stringResource(com.ilyskyo.blancall.R.string.to_review) to MaterialTheme.colorScheme.error
        is EbbinghausScheduler.ReviewStatus.PENDING -> pluralStringResource(com.ilyskyo.blancall.R.plurals.review_in_days, s.daysLeft, s.daysLeft) to MaterialTheme.colorScheme.outline
        is EbbinghausScheduler.ReviewStatus.COMPLETED -> stringResource(com.ilyskyo.blancall.R.string.mastered) to MaterialTheme.colorScheme.primary
        is EbbinghausScheduler.ReviewStatus.PAUSED -> stringResource(com.ilyskyo.blancall.R.string.plan_paused) to MaterialTheme.colorScheme.tertiary
    }
    GlassCard(
        modifier = modifier.heroElement("article/${article.id}")
            .fillMaxWidth(),
        // 与首页卡片同一档「卡片级」圆角（HOME_CARD_SHAPE = 20dp）：
        // 14dp 在这张约 370×72dp 的横向卡片上显得生硬，也与首页观感断层
        shape = SmoothRoundedCornerShape(20.dp),
        // 列表含数十张卡片：关闭逐卡毛玻璃模糊背板，改用半透明染色层，
        // 既保留玻璃观感又彻底消除进入列表时的 GPU 模糊卡顿
        backdrop = false,
        containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else null,
        containerAlpha = if (isSelected) 0.30f else null,
        borderColor = if (isSelected) MaterialTheme.colorScheme.primary else null,
        onClick = { onClick() },
        onLongClick = onLongClick
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // 标签徽标：卡片左上角（标题上方独立一行；不换行，不遮挡既有元素）
            if (tags.isNotEmpty()) {
                TagChipRow(tags = tags, maxChips = 2, onTagClick = onTagClick)
                Spacer(modifier = Modifier.height(4.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showCheckbox) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onClick() },
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 标题**必须完整显示**（硬性要求）：不设行数上限、不省略 ——
                        // 长标题换行撑高卡片，绝不截断、不以省略号收尾
                        Text(
                            text = article.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (statusText != null) {
                            Surface(
                                shape = SmoothRoundedCornerShape(6.dp),
                                color = statusText.component2().copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = statusText.component1(),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusText.component2(),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    val charCount = pluralStringResource(
                        com.ilyskyo.blancall.R.plurals.char_count_short,
                        article.content.length,
                        article.content.length
                    )
                    Text(
                        text = buildString {
                            if (article.author.isNotBlank()) append(article.author.trim()).append("  ·  ")
                            append(charCount).append("  ·  ")
                            append(dateFormat.format(Date(article.createdAt)))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                // 开始练习：固定卡片右侧垂直居中（不再独占一行），胶囊圆角更精致
                Button(
                    onClick = onPractice,
                    modifier = practiceModifier.height(40.dp),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp)
                ) {
                    Text(stringResource(com.ilyskyo.blancall.R.string.practice), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

// ========== PDF 导出逻辑 ==========

/**
 * 空位宽度口径（「挖空 PDF」导出）：把 displayText 中固定的 "___" 占位符逐空替换为
 * 与「被挖字数」等长的全角下划线串（1 个全角下划线 ≈ 1 个汉字书写宽），
 * 打印后可直接按真实字数在空位上手写作答（PdfExporter 以蓝色渲染该串）。
 * displayText 中 "___" 的出现顺序与 [blankLengths] 一一对应
 *（generateSentenceCloze 按句序、句内位置顺序逐空替换）。
 */
internal fun sizeClozeBlanks(displayText: String, blankLengths: List<Int>): String {
    var i = 0
    return Regex("_{3,}").replace(displayText) { _ ->
        // 兜底 3 字宽：长度缺失（理论不可达）时保持原占位观感
        "＿".repeat(blankLengths.getOrElse(i++) { 3 }.coerceAtLeast(1))
    }
}

/**
 * 构建导出配置（纯函数，可单测）：
 * - [asCloze]=false 原文导出：displayText = 完整正文（不含任何挖空/空位），blanks 空；
 * - [asCloze]=true 挖空导出：displayText 保留 "[N] ＿…" 空位呈现（宽度 = 被挖字数），
 *   不得还原为完整原文（回归锚点见 ArticleExportConfigTest）；
 * - [author]：文章作者（可选）——已填（trim 后非空）时由 PdfExporter 按
 *   「标题 → 作者 → 正文」渲染；未填时为空串、不占行（两种导出类型均适用）。
 */
internal fun buildArticleExportConfig(
    title: String, content: String, asCloze: Boolean, author: String = ""
): PdfExporter.ExportConfig =
    if (asCloze) {
        val blancall = BlancallGenerator.generateSentenceCloze(content)
        PdfExporter.ExportConfig(
            title = title,
            displayText = sizeClozeBlanks(blancall.displayText, blancall.blanks.map { it.originalText.length }),
            blanks = blancall.blanks.map { PdfExporter.BlankExportInfo(it.index, it.originalText) },
            includeAnswer = false,
            author = author.trim()
        )
    } else {
        PdfExporter.ExportConfig(
            title = title,
            displayText = content,
            blanks = emptyList(),
            includeAnswer = false,
            author = author.trim()
        )
    }

/**
 * 导出 / 组卷：单篇与多篇走同一个 [PdfExporter.exportPaper]。
 * 多篇时每篇从新页开始，答案页按篇分组；题号在篇内从 1 开始。
 */
private suspend fun exportPaperPdf(
    context: android.content.Context,
    articles: List<Article>,
    asCloze: Boolean,
    maxBlanksPerArticle: Int,
    includeAnswers: Boolean,
) {
    try {
        val sources = articles.map {
            ExamPaper.Source(it.title, it.author, it.content)
        }
        val sections = withContext(Dispatchers.Default) {
            ExamPaper.build(sources, asCloze, maxBlanksPerArticle)
        }
        val suffix = context.getString(
            if (asCloze) com.ilyskyo.blancall.R.string.export_file_suffix_cloze
            else com.ilyskyo.blancall.R.string.export_file_suffix_original
        )
        val fileName = if (articles.size == 1) {
            // 文件名清洗：标题可能含 / \ : 等非法字符（直接拼入会创建子路径导致导出失败）
            val safeName = articles.first().title.trim()
                .replace(Regex("""[\\/:*?"<>|\r\n]"""), "_")
                .take(50)
                .ifBlank { "blancall" }
            "${safeName}_$suffix.pdf"
        } else {
            "Blancall_paper_${System.currentTimeMillis()}.pdf"
        }
        val paperTitle = if (articles.size == 1) {
            articles.first().title
        } else {
            context.getString(com.ilyskyo.blancall.R.string.exam_paper_title, articles.size)
        }
        val file = withContext(Dispatchers.IO) {
            PdfExporter.exportPaper(
                context = context,
                paperTitle = paperTitle,
                sections = sections,
                includeAnswer = includeAnswers,
                fileName = fileName,
            )
        }
        withContext(Dispatchers.Main) {
            PdfExporter.sharePdf(context, file)
        }
    } catch (e: Exception) {
        withContext(Dispatchers.Main) {
            Toast.makeText(
                context,
                context.getString(com.ilyskyo.blancall.R.string.export_failed_reason, e.message.orEmpty()),
                Toast.LENGTH_LONG
            ).show()
        }
    }
}

/**
 * 自适应单行按钮文字：空间不足时自动缩小字号（下限 8sp，上限为默认 labelLarge），
 * 保证单行不换行、始终完整可见（多选底栏按钮多/窄时不再被裁切）。
 * 收敛采用按比例一步缩（0.9×/帧），几帧内到位，避免逐 0.5sp 收缩过慢。
 */
@Composable
private fun AdaptiveButtonLabel(text: String) {
    val style = MaterialTheme.typography.labelLarge
    var fontSize by remember(text) { mutableStateOf(style.fontSize) }
    Text(
        text = text,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        style = style.copy(fontSize = fontSize),
        onTextLayout = { result ->
            // 溢出：按比例收一步（下限 8sp），下一帧重测直至放得下
            if (result.hasVisualOverflow && fontSize.value > 8f) {
                fontSize = (fontSize.value * 0.9f).coerceAtLeast(8f).sp
            }
        }
    )
}

/**
 * 顶栏动作项。
 *
 * @param priority 数字越小越优先保留在栏上；放不下时按优先级倒序收进「⋯」菜单
 * @param icon 非空 = 仅图标按钮（[label] 仍用于无障碍与溢出菜单）
 * @param enabled false 时置灰但仍占位（多选未选任何文章时的「导出」）
 */
private data class ListHeaderAction(
    val key: String,
    val label: String,
    val priority: Int,
    val icon: AppIconKind? = null,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * 列表页顶栏：标题严格不动，右侧动作放不下就收进「⋯」。
 *
 * 改造前标题用 `weight(1f)` 与右侧按钮均分：英文标题 «My Articles» 遇到
 * «AI chat history / Import / Export» 时只剩一个字宽，被压成一字一行（2026-11-05 用户截图）。
 * 现在标题按自然宽度单行显示、绝不收缩；动作组按 [ListHeaderAction.priority] 贪心保留，
 * 只要有任意一项放不下，就在最右侧出现「⋯」把剩下的收进去；全部放得下时不显示「⋯」。
 *
 * 判定用真实文本宽度测量而不是固定断点：六种语言的标题与按钮名长短不同，
 * 写死断点必然在某个语种上失败。
 */
@Composable
private fun ListHeader(
    title: String,
    selecting: Boolean,
    normalActions: List<ListHeaderAction>,
    selectActions: List<ListHeaderAction>,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val titleStyle = MaterialTheme.typography.headlineMedium
    val titleWidthPx = remember(title, titleStyle, measurer, density) {
        measurer.measure(
            text = AnnotatedString(title),
            style = titleStyle,
            maxLines = 1,
            softWrap = false,
        ).size.width.toFloat()
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val headerGapPx = with(density) { 8.dp.toPx() }
        val actionsBudgetPx = (maxWidthPx - titleWidthPx - headerGapPx).coerceAtLeast(0f)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            // 多选 ⇄ 常态仍是整块换脸（淡入淡出），各自按同一预算决定栏上与「⋯」的分配
            StateSwap(targetState = selecting, label = "listTopBarActions") { isSelecting ->
                ListHeaderActions(
                    actions = if (isSelecting) selectActions else normalActions,
                    budgetPx = actionsBudgetPx,
                )
            }
        }
    }
}

/** 顶栏动作组：按预算决定哪些留在栏上、哪些收进「⋯」。 */
@Composable
private fun ListHeaderActions(
    actions: List<ListHeaderAction>,
    budgetPx: Float,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium
    // GlassButton 几何：内容内边距 14dp×2；仅图标按钮 = 18dp 图标 + 内边距
    val iconButtonWidthPx = with(density) { 46.dp.toPx() }
    val textButtonPaddingPx = with(density) { 28.dp.toPx() }
    val gapPx = with(density) { 8.dp.toPx() }

    val widthsPx = remember(actions, labelStyle, measurer, density) {
        actions.map { action ->
            if (action.icon != null) iconButtonWidthPx
            else measurer.measure(
                text = AnnotatedString(action.label),
                style = labelStyle,
                maxLines = 1,
                softWrap = false,
            ).size.width + textButtonPaddingPx
        }
    }
    val visibleIndices = remember(actions, widthsPx, budgetPx) {
        val allWidthPx = widthsPx.sum() + gapPx * (actions.size - 1).coerceAtLeast(0)
        if (allWidthPx <= budgetPx) {
            actions.indices.toList()
        } else {
            // 先给「⋯」和它前面的间距留位，再按优先级贪心保留
            var remainingPx = budgetPx - iconButtonWidthPx - gapPx
            val kept = mutableListOf<Int>()
            actions.indices.sortedBy { actions[it].priority }.forEach { index ->
                val costPx = widthsPx[index] + gapPx
                if (costPx <= remainingPx) {
                    kept += index
                    remainingPx -= costPx
                }
            }
            kept.sorted()
        }
    }
    val hidden = actions.indices
        .filterNot { it in visibleIndices }
        .map { actions[it] }
    var menuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(hidden.isEmpty()) { if (hidden.isEmpty()) menuOpen = false }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        visibleIndices.forEach { index ->
            val action = actions[index]
            GlassButton(
                onClick = action.onClick,
                enabled = action.enabled,
                modifier = Modifier.height(40.dp),
            ) {
                if (action.icon != null) {
                    AppIcon(
                        kind = action.icon,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                        contentDescription = action.label,
                    )
                } else {
                    Text(
                        text = action.label,
                        style = labelStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (hidden.isNotEmpty()) {
            Box {
                GlassButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.height(40.dp),
                ) {
                    AppIcon(
                        kind = AppIconKind.MoreVert,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                        contentDescription = stringResource(com.ilyskyo.blancall.R.string.more),
                    )
                }
                GlassDropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    hidden.forEach { action ->
                        GlassMenuItem(
                            onClick = {
                                menuOpen = false
                                action.onClick()
                            },
                            enabled = action.enabled,
                            label = {
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
