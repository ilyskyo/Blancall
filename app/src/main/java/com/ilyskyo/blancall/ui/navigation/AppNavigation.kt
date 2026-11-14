// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.navigation

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ilyskyo.blancall.R
import com.ilyskyo.blancall.ui.common.AppIconKind
import com.ilyskyo.blancall.ui.common.BottomNavBar
import com.ilyskyo.blancall.ui.common.LocalIsLargeScreen
import com.ilyskyo.blancall.ui.common.Motion
import com.ilyskyo.blancall.ui.common.MotionFade
import com.ilyskyo.blancall.ui.common.NavBarAutoHide
import com.ilyskyo.blancall.ui.common.NavRail
import com.ilyskyo.blancall.ui.common.NavRailWidth
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.ilyskyo.blancall.ui.common.HeroEntry
import com.ilyskyo.blancall.ui.common.HeroTransitionHost
import com.ilyskyo.blancall.ui.common.RevealNav
import com.ilyskyo.blancall.ui.common.RevealPageShell
import com.ilyskyo.blancall.ui.common.revealEnter
import com.ilyskyo.blancall.ui.common.revealExit
import com.ilyskyo.blancall.ui.common.revealPopEnter
import com.ilyskyo.blancall.ui.common.revealPopExit
import com.ilyskyo.blancall.ui.home.HomeScreen
import com.ilyskyo.blancall.ui.home.SentenceCardScreen
import com.ilyskyo.blancall.ui.import.ImportScreen
import com.ilyskyo.blancall.ui.import.ShareImportScreen
import com.ilyskyo.blancall.ui.list.ListScreen
import com.ilyskyo.blancall.ui.ai.AiAnalysisScreen
import com.ilyskyo.blancall.ui.ai.AiConfigScreen
import com.ilyskyo.blancall.ui.ai.AiHistoryScreen
import com.ilyskyo.blancall.ui.ai.AiProfileEditScreen
import com.ilyskyo.blancall.ui.ai.AiScreen
import com.ilyskyo.blancall.ui.practice.PracticeScreen
import com.ilyskyo.blancall.ui.cloze.CustomClozeEditScreen
import com.ilyskyo.blancall.ui.cloze.CustomClozeListScreen
import com.ilyskyo.blancall.ui.reader.ReaderScreen
import com.ilyskyo.blancall.ui.settings.SettingsScreen
import com.ilyskyo.blancall.ui.settings.HelpScreen
import com.ilyskyo.blancall.ui.settings.ContentPackScreen
import com.ilyskyo.blancall.ui.settings.DataInterchangeScreen
import com.ilyskyo.blancall.ui.western.WesternThoughtScreen
import com.ilyskyo.blancall.ui.western.LibraryContentPage
import com.ilyskyo.blancall.ui.western.PdfPreviewScreen
import com.ilyskyo.blancall.ui.statistics.OverviewScreen
import com.ilyskyo.blancall.ui.statistics.StatisticsScreen
import com.ilyskyo.blancall.ui.statistics.StudyFlowScreen
import com.ilyskyo.blancall.ui.statistics.StudyTaskDetailScreen
import com.ilyskyo.blancall.ui.statistics.MistakeNotebookScreen
import com.ilyskyo.blancall.ui.statistics.PracticeHistoryScreen
import com.ilyskyo.blancall.ui.onboarding.GuideAction
import com.ilyskyo.blancall.ui.onboarding.GuideScreen
import com.ilyskyo.blancall.ui.onboarding.GuideSection
import com.ilyskyo.blancall.ui.onboarding.OnboardingScreen
import com.ilyskyo.blancall.ui.search.SearchScreen
import com.ilyskyo.blancall.ui.tag.TagDetailScreen
import com.ilyskyo.blancall.ui.tag.TagManagerScreen
import com.ilyskyo.blancall.ui.theme.AppPrefs
import com.ilyskyo.blancall.ui.viewmodel.BlancallMode
import com.ilyskyo.blancall.ui.viewmodel.SectionMode

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    // 内置素材库：启用任一库后底部导航栏追加「素材库」入口（支持多库扩展）
    val enabledLibraries by AppPrefs.builtInLibraryKeysFlow.collectAsState()
    // 玻璃开关：关闭时页面不需要录屏给 drawBackdrop 采样
    val navGlass by AppPrefs.navLiquidGlassFlow.collectAsState()
    // AI 关闭时「使用引导」不展示 AI 条目：入口在设置里已被藏起，引导也不该指路
    val aiEnabled by AppPrefs.aiEnabledFlow.collectAsState()
    // 当前路由（用于底部导航栏高亮）
    val currentBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStack?.destination?.route

    // 首次使用引导页：首次启动展示一次，设置里也可重看。
    // 引导页是"压入 home 之上的子页面"，完成后 popBackStack() 归位——
    // 不能把它当作 startDestination，否则 findStartDestination() 锚点漂移，
    // 会导致点「首页」tab 时 home 不在返回栈里、被当子页压到当前页之上。
    val onboardingSeen by AppPrefs.onboardingSeenFlow.collectAsState()
    var onboardingLaunched by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!onboardingSeen && !onboardingLaunched) {
            onboardingLaunched = true
            navController.navigate("onboarding")
        }
    }

    // 底部导航栏根页面：home/list/overview 固定，开启内置素材库时追加 philo
    val rootRoutes = listOf("home", "list", "overview") +
        if (enabledLibraries.isNotEmpty()) listOf("philo") else emptyList()
    // 按「根 tab 归属」匹配，覆盖各根页面的直接子路由（如 statistics/xxx、philo_content/xxx），
    // 保证进入子页面时底部导航栏仍可见且高亮正确，用户可随时点其它 tab 跳出。
    val currentTab = when {
        currentRoute == "home" || currentRoute?.startsWith("home/") == true -> 0
        currentRoute == "list" || currentRoute?.startsWith("list/") == true -> 1
        currentRoute == "overview" || currentRoute?.startsWith("statistics/") == true ||
            currentRoute == "study_flow" || currentRoute?.startsWith("study_task/") == true -> 2
        // 仅素材库卡片页与内容包页（纯 Compose）显示底部导航栏；
        // WebView 内容页（philo_content）不归 tab——隐藏玻璃条，避免液态玻璃
        // 持续折射 WebView 导致的闪烁（与 settings/reader 子页同策略）
        currentRoute == "philo" || currentRoute == "philo_packs" -> 3
        else -> -1
    }
    // 首页不再显示左下角入口按钮（入口已迁移到底部导航栏，导航栏固定启用）

    // tab 切换：回到根页面栈，避免子页面残留
    fun selectTab(index: Int) {
        // 点击**当前 tab**（如在首页点「首页」）：直接忽略，不做任何导航。
        // ⚠️ 原实现放任 navigateToTab 走一遍（依赖 launchSingleTop “幂等”），
        // 真机实测同 tab 点击仍会出现一次「白色遮挡刷新」（页面重建/转场中间帧）；
        // 同 tab 点击本就不应有任何视觉变化，直接短路最稳。
        // 点击**当前 tab**：已经在根页面时直接忽略（不做任何导航）；
        // 若当前在该 tab 的子页面（统计子页 / 学习任务 / 素材库内容包），回到该 tab 根页——
        // 否则「点底栏回列表」在子页上会完全没反应。
        if (index == currentTab && currentRoute == rootRoutes.getOrNull(index)) return
        val route = rootRoutes.getOrNull(index) ?: return
        navController.navigateToTab(route)
    }

    // tab 根页返回＝退出应用：4 个根页面真正平级，返回键不退回上一 tab、也不回启动页。
    //
    // ⚠️ 这是全应用**唯一**的「根页返回」注册点。各根页（我的文章 / 数据 / 素材库）
    // 曾经在各自文件里又写了一份无条件 BackHandler{finish()}：旧版 BackHandler 走
    // OnBackPressedDispatcher，重复注册结果相同、无害；activity 1.13 起 BackHandler
    // 改投 NavigationEventDispatcher（与 NavHost 同一套，按注册顺序响应），
    // 多出来的那份会抢在 NavHost 前面把 Activity 结束掉——转场中途按返回尤其明显。
    // 新增根 tab 时只在这里登记路由，不要在页面里再注册。
    val navContext = LocalContext.current
    BackHandler(enabled = currentRoute in rootRoutes) {
        val activity = navContext as? Activity
        if (activity != null) activity.finish()
        else navController.popBackStack()
    }

    // ── 处理通知点击跳转 ──
    // 合并为单一消费：collect 即消费，避免双重导航；
    // Channel(CONFLATED) 保证冷启动期间投递的路由也能在收集开始后被收到，
    // 且消费后即从缓冲移除，配置变更（旋转）不会重复触发。
    LaunchedEffect(Unit) {
        NavigationDispatcher.pendingRoute.collect { route ->
            navController.navigate(route) {
                popUpTo("home") { inclusive = false }
            }
        }
    }

    // ── 系统分享：Intent → 确认页（绝不静默建文章）──
    var sharedText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        ShareTextDispatcher.events.collect { text ->
            sharedText = text
            navController.navigate("share_import") { launchSingleTop = true }
        }
    }

    // ══════════════════════════════════════════════════════
    // 导航过渡动画
    //
    // 方向语义（极易写反，已对 AnimatedContent 源码核对）：
    // SlideDirection 说的是**内容移动的方向**，不是「从哪一侧来」——
    //   Left  = 内容向左移 = 进场页从右边缘来 / 退场页往左边缘去
    //   Right = 内容向右移 = 进场页从左边缘来 / 退场页往右边缘去
    // 于是规范配对是：前进两个都用 Left（两页一起向左走，像一张纸被推走），
    // 返回两个都用 Right（两页一起向右走）。
    //
    // 改造前这里是 exitSlide=Right、popEnter=Left、popExit 只有淡出 ——
    // 三处方向互相矛盾，返回时播放的其实是一套「前进」的动效语言。
    //
    // 视差：跟随方向的那一页走满幅（它要把对面完全盖住/让开），
    // 另一页只走 Motion.slideParallax，读起来像「一层被掀开」而不是两页对撞。
    //
    // 位移一律弹簧、alpha 一律 tween（参数见 Motion / MotionFade）：
    // 进场页用 NoBouncy，因为滑动终点是 x=0，任何过冲都会推过终点、
    // 在 trailing 边缘露出窗口底色，在最整宽的页面滑动上表现为一次白闪。
    //
    // 跟手不用自己写：NavHost 内部用 SeekableTransitionState + PredictiveBackHandler
    // 把下面声明的 pop 转场直接 seek 到手势进度。前提是没有自装的 BackHandler
    // 抢掉这次手势 —— 各页只在「返回有别的含义」时才注册（见各页的 enabled 条件）。
    //
    // 已核 activity-compose 1.10.1 源码：NavHost 跑在嵌套 ComposeView 里也能拿到分发器，
    // 因为 LocalOnBackPressedDispatcherOwner.current 会依次回退
    // 「provides → view tree → LocalContext」，故无需再显式 provides 一次。
    // ══════════════════════════════════════════════════════

    // 前进导航：新页从右边缘推入
    val enterSlide: (AnimatedContentTransitionScope<*>.() -> EnterTransition) = {
        slideIntoContainer(
            AnimatedContentTransitionScope.SlideDirection.Left,
            Motion.pageEnter()
        )
    }

    // 前进导航：旧页向左让位（只走视差量，末尾补一点淡出免得在左缘留一条残留）
    val exitSlide: (AnimatedContentTransitionScope<*>.() -> ExitTransition) = {
        slideOutOfContainer(
            AnimatedContentTransitionScope.SlideDirection.Left,
            Motion.pageExit(),
            targetOffset = { Motion.parallaxOffset(it) }
        ) + fadeOut(MotionFade.alpha(MotionFade.exit))
    }

    // 返回：当前页向右推出（走满幅，下面的页面才露得干净）
    val popExitSlide: (AnimatedContentTransitionScope<*>.() -> ExitTransition) = {
        slideOutOfContainer(
            AnimatedContentTransitionScope.SlideDirection.Right,
            Motion.pageExit()
        )
    }

    // 返回：上一页回位。
    //
    // 两个坑都在这四行里，都是真机录像抓出来的（用户 2026-10-09 的视频）：
    // ① 偏移量必须带**负号**。`slideIntoContainer(Right)` 的默认起点在左边缘外，
    //    这里只想让它少走一点（视差），所以是「从左边偏 25% 处」出发 ——
    //    写成正的 `it * 0.25` 会变成「从右侧 25% 处往左滑」，转场中段屏幕左侧
    //    有一条**两页都没盖住**的区域，露出窗口底色，读起来像闪了一下白板。
    // ② 进场页**不加淡入**。半透明的新页压在还没走干净的旧页上 = 两页重影，
    //    而且它要等 alpha 走完才「读得清」，这就是「下一页面出来太慢」的实底。
    //    旧版（v7.2.4）回退方向的进场也只有 tween(250) 位移、没有 fade。
    val popEnterSlide: (AnimatedContentTransitionScope<*>.() -> EnterTransition) = {
        slideIntoContainer(
            AnimatedContentTransitionScope.SlideDirection.Right,
            Motion.pageEnter(),
            initialOffset = { Motion.parallaxOffset(it) }
        )
    }

    // 设置系父页的返回：下层页**不位移**，只淡回全亮。
    //
    // 只给 settings 用。它的子页（内容包 / 标签管理 / 数据互换 / 帮助 / AI 配置…）
    // 返回时原来下层也跟着视差滑动 —— 两层一起动，且没有明暗过渡；留白大的页面
    // （内容包空态）尤其明显。淡入参数与 revealPopEnter 同一条（MotionFade.enter），
    // 同属「下层重新露出」这件事。
    val popEnterFade: (AnimatedContentTransitionScope<*>.() -> EnterTransition) = {
        fadeIn(MotionFade.alpha(MotionFade.enter))
    }

    // 底部导航模式：根页面 tab 切换用极短渐隐（crossfade）。
    // 原本 EnterTransition.None 会让 AnimatedContent 在切换瞬间新旧两页同帧叠加残留（首页⇄我的文章时最易
    // 看出“Blancall”标题残影）；极短淡入淡出让旧页明确淡出、新页淡入，杜绝同帧残影且观感依旧利索。
    // 这不是动效而是「防残影」，所以刻意保持比任何入场动画都短，且进出等长。
    val noneTransition: (AnimatedContentTransitionScope<*>.() -> EnterTransition) =
        { fadeIn(MotionFade.alpha(MotionFade.tabCross)) }
    val noneExitTransition: (AnimatedContentTransitionScope<*>.() -> ExitTransition) =
        { fadeOut(MotionFade.alpha(MotionFade.tabCross)) }

    // ── 预测性返回手势进行中（跟手阶段）的 pop 转场 ──
    //
    // navigation-compose 2.10 起，手势期间只认 NavHost 上的两个 predictivePop* 参数，
    // 各 composable 里声明的 popExit / popEnter 在手势中**完全不参与**。
    // 已核 2.10.2 字节码：NavHostKt 在 inPredictiveBack 分支里先查 destination 的
    // predictive 字段，而 composable() 从未暴露该字段（ComposeNavigatorDestinationBuilder
    // 连对应属性都没有）⇒ 恒为 null；随后落到 NavHost 同名参数，其默认值来自
    // DefaultNavTransitions：popExit = scaleOut(targetScale = 0.7f)、popEnter = fadeIn(spring)，
    // 且缩放原点固定为屏幕中心。
    //
    // 于是升级后所有页面在手势里都「从屏幕中心缩到 70%」：首页文章卡 / 最近使用 / 句子卡
    // 不再缩回点击处、设置页不再淡回、学习任务流不再垂直收回——用户 2026-10-26 报的就是这个。
    //
    // 这里按各页既有规则显式分发一次，让「跟手时」和「松手后」保持同一套动效语言。
    // ⚠️ 新增或修改路由的 pop 转场时，必须同步这两个分支，否则手势与松手会长得不一样。
    val predictivePopExitTransition:
        AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = { _ ->
        when (RevealNav.baseRoute(initialState.destination.route ?: "")) {
            // 根部 tab 页：本来就没有 pop 动画（返回等于退出应用，由 BackHandler 接管）
            "home", "list", "overview", "philo" -> noneExitTransition()
            // 下拉出来的任务流：向上收回
            "study_flow" -> slideOutVertically(
                targetOffsetY = { -it },
                animationSpec = Motion.pageExit()
            )
            // 任务详情：整页只淡，位移留给共享元素
            "study_task" -> fadeOut(MotionFade.alpha(MotionFade.exit))
            // 触点浮起页：缩回点击处（原点来自登记表，不是屏幕中心）
            "reader", "sentence_cards" -> revealPopExit(popExitSlide())
            else -> popExitSlide()
        }
    }

    val predictivePopEnterTransition:
        AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition = { _ ->
        when (RevealNav.baseRoute(targetState.destination.route ?: "")) {
            "home", "list", "overview", "philo" -> noneTransition()
            "study_flow" -> EnterTransition.None
            "study_task" -> fadeIn(MotionFade.alpha(MotionFade.enter))
            "reader", "sentence_cards" -> revealPopEnter(popEnterSlide())
            // 设置系的父页：下层不位移、只淡回（与 popEnterFade 同一条）
            "settings" -> popEnterFade()
            else -> popEnterSlide()
        }
    }

    // ── 大屏适配：宽度 ≥600dp（平板竖屏 / 折叠屏展开 / 手机与平板横屏）改用侧边导航栏 ──
    // 依据 Material 3 规范：Compact(<600) 底栏 / Medium(600–839) 侧栏 / Expanded(≥840) 侧栏。
    // 横屏用侧栏的实质理由：横屏竖向空间稀缺而横向富余，底栏会再切掉 64dp。
    val isLargeScreen = LocalIsLargeScreen

    // 页面级「临时收起底栏」请求（长按操作栏 / 编辑态贴底显示时不遮挡；
    // 滚动驱动收起见 rememberAutoHideNavBarOnScroll）
    val navBarAutoHidden by NavBarAutoHide.hidden.collectAsState()

    // 页面内容的采样层：整页录进一个 GraphicsLayer，底栏/侧栏用 drawBackdrop 采样。
    // 不再需要专用 FrameLayout + 嵌套 ComposeView（那层只为旧 AndroidView 玻璃服务）。
    val pageBackdrop = rememberLayerBackdrop()
    // 只有「根 tab 页 + 玻璃开启 + 导航面确实在场」时才录整页：
    // 子页（设置/阅读/练习/WebView）没有导航栏，不该为装饰效果持续采样；
    // 窄屏滚动自动收起底栏期间同理——没人采样，整页录制纯属白烧帧。
    // 大屏侧栏不受 navBarAutoHidden 控制（见下方 NavRail），必须继续录。
    val needsPageBackdrop =
        currentTab >= 0 && navGlass && (isLargeScreen || !navBarAutoHidden)

    // 侧栏让位宽度：NavHost 与侧栏现在同处外层组合，直接读这个值即可。
    val railReserved = if (isLargeScreen && currentTab >= 0) NavRailWidth else 0.dp

    // 触点展开转场：把导航表面尺寸（window px）与大屏侧栏让位偏移同步给 RevealNav，
    // 用于把触点 window 坐标换算成归一化变换原点（旋转 / 侧栏切换自动更新）。
    // 读的是外层组合的窗口尺寸 —— 触点 boundsInWindow 同样是 window 坐标，两者同基准。
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    SideEffect {
        RevealNav.updateSurface(
            windowInfo.containerSize.width,
            windowInfo.containerSize.height,
            with(density) { railReserved.toPx() },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
    // 页面内容直接进入外层组合；layerBackdrop 把整页录进 GraphicsLayer，
    // 底栏/侧栏再以 drawBackdrop 采样，不再需要专用 FrameLayout + 嵌套 ComposeView。
    // 全窗背景层同时给「侧栏让位区」铺底色，玻璃才有内容可折射。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(
                if (needsPageBackdrop) Modifier.layerBackdrop(pageBackdrop) else Modifier
            )
    ) {
                            // 侧栏让位区不再铺「氛围底」：侧栏已从通栏长条改成
                            // 按内容高度收缩的悬浮坞，通栏色阶会在坞的上下露出成一条
                            // 无主的淡紫色带；而 Kotlin UI 也不允许渐变装饰。
                            HeroTransitionHost {
                            NavHost(
        // 大屏时给悬浮侧栏让位（内容整体右移 76dp；窄屏为 0 不加边距）
        modifier = Modifier.padding(start = railReserved),
        navController = navController,
        // 手势跟手阶段用的 pop 转场：不传则落到 2.10 的内建默认值（从屏幕中心缩到 70%），
        // 各页自己的 popExit / popEnter 在手势中会被完全忽略。详见上方两个 lambda 的说明。
        predictivePopExitTransition = predictivePopExitTransition,
        predictivePopEnterTransition = predictivePopEnterTransition,
        // 恒以 home 为导航栈底（四个根 tab 平级、无上下级）：首启引导页是
        // 压入 home 之上的子页（见上方 LaunchedEffect），完成后 popBackStack 归位。
        // 若以 onboarding 为 startDestination，findStartDestination/popUpTo 锚点
        // 会永久漂移成 onboarding，导致「点首页 tab 回不去/出现预测性返回手势」。
        startDestination = "home"
    ) {
        composable(
            "home",
            enterTransition = noneTransition,
            exitTransition = noneExitTransition,
            popExitTransition = noneExitTransition,
            popEnterTransition = noneTransition
        ) {
            HeroEntry(this) {
                HomeScreen(navController)
            }
        }

        composable(
            "import",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            ImportScreen(navController)
        }

        // 系统分享 / 文本选择菜单进入的确认页
        composable(
            "share_import",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            ShareImportScreen(
                navController = navController,
                initialText = sharedText,
                onInitialConsumed = { sharedText = null }
            )
        }

        composable(
            "list",
            enterTransition = noneTransition,
            exitTransition = noneExitTransition,
            popExitTransition = noneExitTransition,
            popEnterTransition = noneTransition
        ) {
            HeroEntry(this) {
                ListScreen(navController)
            }
        }

        composable(
            // read=true：使用引导直达沉浸阅读页（「遮挡自定义」要在阅读页里才能打开）
            route = "reader/{articleId}?read={read}",
            arguments = listOf(
                navArgument("articleId") { type = NavType.LongType },
                navArgument("read") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            ),
            // 首页卡点进来 = 从触点放大铺开；没有登记锚点的入口（列表页、搜索页、深链）
            // 一律回退普通滑入，reveal 解析对同一导航可重复求值。
            enterTransition = { revealEnter(enterSlide()) },
            exitTransition = { revealExit(exitSlide()) },
            popExitTransition = { revealPopExit(popExitSlide()) },
            popEnterTransition = { revealPopEnter(popEnterSlide()) }
        ) { backStackEntry ->
            val articleId = backStackEntry.arguments?.getLong("articleId") ?: 0L
            val startReading = backStackEntry.arguments?.getBoolean("read") ?: false
            RevealPageShell(backStackEntry.id) {
                HeroEntry(this) {
                    ReaderScreen(navController, articleId, startReading)
                }
            }
        }

        // 自定义挖空配置列表页（新建 / 点击编辑或直接开练 / 长按开始练习·重命名·删除）
        // pick=true：来自模式选择「练一把」流程，点配置直接开始练习
        composable(
            route = "custom_cloze_list/{articleId}?pick={pick}",
            arguments = listOf(
                navArgument("articleId") { type = NavType.LongType },
                navArgument("pick") {
                    type = NavType.StringType
                    defaultValue = "false"
                }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val articleId = backStackEntry.arguments?.getLong("articleId") ?: 0L
            val pick = backStackEntry.arguments?.getString("pick") == "true"
            CustomClozeListScreen(navController, articleId, pick)
        }

        // 自定义挖空模板编辑页（按文章保存多套配置）；pick=true：保存后直接开始练习
        composable(
            route = "custom_cloze_edit/{articleId}?configId={configId}&pick={pick}",
            arguments = listOf(
                navArgument("articleId") { type = NavType.LongType },
                navArgument("configId") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument("pick") {
                    type = NavType.StringType
                    defaultValue = "false"
                }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val articleId = backStackEntry.arguments?.getLong("articleId") ?: 0L
            val configId = backStackEntry.arguments?.getLong("configId") ?: -1L
            val pick = backStackEntry.arguments?.getString("pick") == "true"
            CustomClozeEditScreen(navController, articleId, configId, pick)
        }

        composable(
            route = "practice/{articleId}?mode={mode}&resume={resume}&sectionMode={sectionMode}&configId={configId}&focusSentence={focusSentence}&oneShot={oneShot}&budget={budget}&guide={guide}",
            arguments = listOf(
                navArgument("articleId") { type = NavType.LongType },
                navArgument("mode") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("resume") {
                    type = NavType.StringType
                    defaultValue = "false"
                },
                navArgument("sectionMode") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("configId") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument("focusSentence") {
                    // 句级薄弱榜直达（B3-1）：只练该句所在段；-1 = 不聚焦
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("oneShot") {
                    // 一次性挖空 token（遮挡转练 / 错题只练这一批）；0 = 无
                    type = NavType.LongType
                    defaultValue = 0L
                },
                navArgument("budget") {
                    // 时间预算（分钟）；0 = 无。到点只提醒收尾，不强制中断。
                    type = NavType.IntType
                    defaultValue = 0
                },
                navArgument("guide") {
                    // 使用引导进入：模式选择卡上多一句「先选模式再拖标题」的说明
                    type = NavType.BoolType
                    defaultValue = false
                }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val articleId = backStackEntry.arguments?.getLong("articleId") ?: 0L
            val modeStr = backStackEntry.arguments?.getString("mode") ?: ""
            val resumeStr = backStackEntry.arguments?.getString("resume") ?: "false"
            val sectionModeStr = backStackEntry.arguments?.getString("sectionMode") ?: ""
            val initialMode = try { BlancallMode.valueOf(modeStr) } catch (_: IllegalArgumentException) { null }
            val initialSectionMode = try { SectionMode.valueOf(sectionModeStr) } catch (_: IllegalArgumentException) { null }
            PracticeScreen(
                navController, listOf(articleId), initialMode,
                resume = resumeStr == "true",
                initialSectionMode = initialSectionMode,
                initialConfigId = backStackEntry.arguments?.getLong("configId") ?: -1L,
                initialFocusSentence = backStackEntry.arguments?.getInt("focusSentence") ?: -1
            )
        }

        composable(
            route = "cross/{articleIds}?budget={budget}",
            arguments = listOf(
                navArgument("articleIds") { type = NavType.StringType },
                navArgument("budget") {
                    type = NavType.IntType
                    defaultValue = 0
                }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val idsStr = backStackEntry.arguments?.getString("articleIds") ?: ""
            val ids = idsStr.split(",").mapNotNull { it.toLongOrNull() }
            if (ids.isEmpty()) {
                // ids 为空时不进入练习（避免 PracticeScreen 永远"准备中"），返回首页
                LaunchedEffect(Unit) {
                    navController.navigate("home") {
                        popUpTo("home") { inclusive = true }
                    }
                }
            } else {
                PracticeScreen(navController, ids)
            }
        }

        composable(
            "overview",
            enterTransition = noneTransition,
            exitTransition = noneExitTransition,
            popExitTransition = noneExitTransition,
            popEnterTransition = noneTransition
        ) {
            OverviewScreen(navController)
        }

        // 学习任务流：由全局统计页下拉进入，所以转场与手势同向 ——
        // 新页从顶部向下盖住统计页，返回时向上收回；旧页保持原地（不再横向让位），
        // 否则「下拉出来的一页」会被读成一次普通的前进导航。
        composable(
            "study_flow",
            enterTransition = {
                slideInVertically(
                    initialOffsetY = { -it },
                    animationSpec = Motion.pageEnter()
                )
            },
            exitTransition = { ExitTransition.None },
            popExitTransition = {
                slideOutVertically(
                    targetOffsetY = { -it },
                    animationSpec = Motion.pageExit()
                )
            },
            popEnterTransition = { EnterTransition.None }
        ) {
            HeroEntry(this) {
                StudyFlowScreen(navController)
            }
        }

        // 任务详情：与任务卡共用 hero 节点，双向都以「卡片长大/缩回」为一镜到底的主叙事；
        // 整页只做淡入淡出，把位移让给共享元素，否则会读成「卡片在飞 + 页面也在滑」两件事。
        composable(
            route = "study_task/{articleId}",
            arguments = listOf(
                navArgument("articleId") { type = NavType.LongType }
            ),
            enterTransition = { fadeIn(MotionFade.alpha(MotionFade.enter)) },
            exitTransition = { fadeOut(MotionFade.alpha(MotionFade.exit)) },
            popExitTransition = { fadeOut(MotionFade.alpha(MotionFade.exit)) },
            popEnterTransition = { fadeIn(MotionFade.alpha(MotionFade.enter)) }
        ) { backStackEntry ->
            val articleId = backStackEntry.arguments?.getLong("articleId") ?: 0L
            HeroEntry(this) {
                StudyTaskDetailScreen(navController, articleId)
            }
        }

        composable(
            "settings",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            // 返回时下层（设置页）不位移、只淡入，见 popEnterFade 的说明
            popEnterTransition = popEnterFade
        ) {
            SettingsScreen(navController)
        }

        // 今日计划：首页计划卡点开后的全部清单（数组只在清单里看，首页仍只给三条）
        composable(
            "today_plan",
            enterTransition = { fadeIn(MotionFade.alpha(MotionFade.enter)) },
            exitTransition = { fadeOut(MotionFade.alpha(MotionFade.exit)) },
            popExitTransition = { fadeOut(MotionFade.alpha(MotionFade.exit)) },
            popEnterTransition = { fadeIn(MotionFade.alpha(MotionFade.enter)) }
        ) {
            HeroEntry(this) {
                com.ilyskyo.blancall.ui.home.TodayPlanScreen(navController)
            }
        }

        // 待复习清单：首页「要复习的任务」卡点开，分「今日到期 / 已逾期」两组
        composable(
            "due_list",
            enterTransition = { fadeIn(MotionFade.alpha(MotionFade.enter)) },
            exitTransition = { fadeOut(MotionFade.alpha(MotionFade.exit)) },
            popExitTransition = { fadeOut(MotionFade.alpha(MotionFade.exit)) },
            popEnterTransition = { fadeIn(MotionFade.alpha(MotionFade.enter)) }
        ) {
            HeroEntry(this) {
                com.ilyskyo.blancall.ui.home.DueListScreen(navController)
            }
        }

        // 首页搜索页（搜索标题 / 正文 / 添加日期）
        composable(
            "search",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            HeroEntry(this) {
                SearchScreen(navController)
            }
        }

        // 文章标签管理页（设置 → 内容管理 → 文章标签；?tagId= 时直接打开该标签的文章管理）
        composable(
            route = "tag_manager?tagId={tagId}",
            arguments = listOf(
                navArgument("tagId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            TagManagerScreen(
                navController,
                initialTagId = backStackEntry.arguments?.getLong("tagId") ?: -1L,
            )
        }

        // 标签主页：统计 / 跨文复习 / 句子卡 / 文章列表 / 管理文章
        composable(
            route = "tag/{tagId}",
            arguments = listOf(
                navArgument("tagId") { type = NavType.LongType }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val tagId = backStackEntry.arguments?.getLong("tagId") ?: -1L
            TagDetailScreen(navController, tagId)
        }

        // 句子卡片大卡片界面（首页小卡片点入；华为堆叠形态：划卡 + 三键评级）
        // limit：时长预算入口按分钟折算的本次句数上限；0 = 不限（日常进入与「复习全部」）
        // articleId / tagId：从文章详情页/任务详情/标签主页进入时的来源限定（-1 = 不限定）
        composable(
            route = "sentence_cards?limit={limit}&articleId={articleId}&tagId={tagId}",
            arguments = listOf(
                navArgument("limit") {
                    type = NavType.IntType
                    defaultValue = 0
                },
                navArgument("articleId") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument("tagId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            ),
            enterTransition = { revealEnter(enterSlide()) },
            exitTransition = { revealExit(exitSlide()) },
            popExitTransition = { revealPopExit(popExitSlide()) },
            popEnterTransition = { revealPopEnter(popEnterSlide()) }
        ) { backStackEntry ->
            val limit = backStackEntry.arguments?.getInt("limit") ?: 0
            val articleId = backStackEntry.arguments?.getLong("articleId") ?: -1L
            val tagId = backStackEntry.arguments?.getLong("tagId") ?: -1L
            RevealPageShell(backStackEntry.id) {
                HeroEntry(this) {
                    SentenceCardScreen(
                        navController,
                        queueLimit = limit,
                        scopeArticleId = articleId,
                        scopeTagId = tagId,
                    )
                }
            }
        }

        // 首次使用引导页（首启自动进入；设置里可从「帮助」重看）
        composable(
            "onboarding",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            OnboardingScreen(navController)
        }

        // 操作地图：从设置「帮助 → 使用引导」进入，逐条把隐藏操作带到真界面上重演
        composable(
            "guide",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            GuideScreen(
                navController = navController,
                extraSections = if (!aiEnabled) emptyList() else listOf(
                    GuideSection(
                        title = "AI",
                        actions = listOf(
                            GuideAction(
                                icon = AppIconKind.School,
                                title = stringResource(R.string.guide_ai_bubble),
                                desc = stringResource(R.string.guide_ai_bubble_desc),
                                route = "ai?ids={id}",
                                needsArticle = true,
                                coachKeys = listOf("ai_bubble_long_press"),
                            )
                        )
                    )
                )
            )
        }

        composable(
            "help",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            HelpScreen(navController)
        }

        // 内容包（设置 → 拓展功能）
        composable(
            "content_packs",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            ContentPackScreen(navController)
        }

        // 数据互换（JSON 导出 / CSV 导入）
        composable(
            "data_interchange",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            DataInterchangeScreen(navController)
        }

        // 内置素材库卡片页（底部「素材库」tab 进入，同级根页面，无返回键）
        // 与 home/list/overview 一样：底部导航模式下 tab 切换无动画，直接出现
        composable(
            "philo",
            enterTransition = noneTransition,
            exitTransition = noneExitTransition,
            popExitTransition = noneExitTransition,
            popEnterTransition = noneTransition
        ) {
            WesternThoughtScreen(navController)
        }

        // 素材库内容包页：从素材库根 tab 进入，保留底部导航并高亮素材库；
        // 设置里的「内容包」仍走 content_packs（设置子页，不显示底栏）。
        composable(
            "philo_packs",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            ContentPackScreen(navController)
        }

        // 素材库内容页（点卡片进入对应库 WebView）
        composable(
            route = "philo_content/{libraryId}",
            arguments = listOf(
                navArgument("libraryId") { type = NavType.StringType }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val libraryId = backStackEntry.arguments?.getString("libraryId") ?: "western"
            LibraryContentPage(navController, libraryId)
        }

        // 内置 PDF 预览页（点开素材库单篇 PDF 在 app 内预览）
        composable(
            route = "pdf_preview?asset={asset}&title={title}",
            arguments = listOf(
                navArgument("asset") { type = NavType.StringType; defaultValue = "" },
                navArgument("title") { type = NavType.StringType; defaultValue = "" }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val asset = backStackEntry.arguments?.getString("asset") ?: ""
            val title = backStackEntry.arguments?.getString("title") ?: ""
            PdfPreviewScreen(navController, asset, title.takeIf { it.isNotBlank() })
        }

        // 全部练习记录：日历按日 / 弱点画像按错误类型下钻；也承载跨文记录
        composable(
            route = "practice_history?day={day}&errorType={errorType}",
            arguments = listOf(
                navArgument("day") {
                    type = NavType.LongType
                    defaultValue = 0L
                },
                navArgument("errorType") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            PracticeHistoryScreen(
                navController,
                initialDayEpoch = backStackEntry.arguments?.getLong("day") ?: 0L,
                initialErrorType = backStackEntry.arguments?.getString("errorType").orEmpty(),
            )
        }

        composable(
            route = "statistics/{articleId}",
            arguments = listOf(
                navArgument("articleId") { type = NavType.LongType }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val articleId = backStackEntry.arguments?.getLong("articleId") ?: 0L
            StatisticsScreen(navController, articleId)
        }

        // 错题本：文章统计页 / 总览页 / 弱点画像进入；articleId=-1 表示全部文章
        composable(
            route = "mistakes?articleId={articleId}&errorType={errorType}",
            arguments = listOf(
                navArgument("articleId") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument("errorType") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            MistakeNotebookScreen(
                navController,
                initialArticleId = backStackEntry.arguments?.getLong("articleId") ?: -1L,
                initialErrorType = backStackEntry.arguments?.getString("errorType").orEmpty(),
            )
        }

        composable(
            route = "ai?ids={ids}",
            arguments = listOf(
                navArgument("ids") { type = NavType.StringType; defaultValue = "" }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val idsStr = backStackEntry.arguments?.getString("ids") ?: ""
            val ids = idsStr.split(",").mapNotNull { it.toLongOrNull() }
            if (ids.isEmpty()) {
                // ids 为空时不进入对话页（避免空上下文），直接返回
                LaunchedEffect(Unit) {
                    navController.popBackStack()
                }
            } else {
                AiScreen(navController, ids)
            }
        }

        // AI 历史对话列表（?section=analysis 时只显示训练分析）
        composable(
            "ai_history?section={section}",
            arguments = listOf(
                navArgument("section") {
                    type = NavType.StringType
                    defaultValue = "all"
                }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { entry ->
            AiHistoryScreen(
                navController,
                initialSection = entry.arguments?.getString("section") ?: "all"
            )
        }

        // 训练分析详情：独立页（成绩条 + 正文排版 + 删除）。
        // 原先是 AlertDialog —— 一篇三百字的分析塞不进确认框，正文只能排成一坨。
        composable(
            route = "ai_analysis/{createdAt}",
            arguments = listOf(
                navArgument("createdAt") { type = NavType.LongType }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            AiAnalysisScreen(
                navController = navController,
                createdAt = backStackEntry.arguments?.getLong("createdAt") ?: 0L
            )
        }

        // AI 历史对话详情（继续对话）
        composable(
            route = "ai_resume/{sessionId}",
            arguments = listOf(
                navArgument("sessionId") { type = NavType.LongType }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val sessionId = backStackEntry.arguments?.getLong("sessionId") ?: 0L
            AiScreen(navController, resumeSessionId = sessionId)
        }

        // AI 配置管理（对话配置 + 联网搜索配置，开关式选择）
        composable(
            "ai_config",
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) {
            AiConfigScreen(navController)
        }

        // AI 配置新建 / 编辑（type: chat / search；id 为空 = 新建）
        composable(
            route = "ai_profile_edit/{type}?id={id}",
            arguments = listOf(
                navArgument("type") { type = NavType.StringType },
                // 注意：StringType 非空，可选参数用空串默认值（null 会导致启动闪退）
                navArgument("id") { type = NavType.StringType; defaultValue = "" }
            ),
            enterTransition = enterSlide,
            exitTransition = exitSlide,
            popExitTransition = popExitSlide,
            popEnterTransition = popEnterSlide
        ) { backStackEntry ->
            val type = backStackEntry.arguments?.getString("type") ?: "chat"
            val id = backStackEntry.arguments?.getString("id")?.ifBlank { null }
            AiProfileEditScreen(navController, type = type, profileId = id)
        }
    } // close NavHost
    } // close HeroTransitionHost
    } // close 页面 Box（layerBackdrop 采样源）

    // 侧边导航栏（仅大屏）：悬浮在页面内容之上（左缘）。
    // 与底栏共用同一个 pageBackdrop，不再依赖 AndroidView 采样。
    if (isLargeScreen && currentTab >= 0) {
        NavRail(
            modifier = Modifier.align(Alignment.TopStart),
            currentTab = currentTab,
            onSelect = { selectTab(it) },
            showLibraryTab = enabledLibraries.isNotEmpty(),
            backdrop = pageBackdrop
        )
    }

        // ── 底部导航栏（仅窄屏；大屏由左侧 NavRail 承接） ──
        // 悬浮于页面内容之上（Box z 上层），玻璃通过 drawBackdrop 折射页面实时内容。
        // 进入/离开根 tab 页面时使用下滑+淡出动画（避免闪现消失）。
        // 大屏下 visible 恒为 false：AnimatedVisibility 会走完整下滑出场动画，
        // 因此旋转/折叠展开时是「底栏滑走、侧栏出现」的自然交接，而非硬切。
        // navBarAutoHidden：页面请求临时收起（长按多选 / 首页编辑态 / 滚动前进）——
        // 走同一条下滑出场动画，退出状态自动滑回。
        AnimatedVisibility(
            visible = currentTab >= 0 && !isLargeScreen && !navBarAutoHidden,
            // 进出等长等谱：改造前是 320/300 两套时长、入场淡入还多带 80ms 延迟，
            // 收起与弹出的节奏对不上，快速滚动时底栏会「闪一下再走」。
            // 位移交给弹簧（Motion.sheetSlide，NoBouncy：底栏终点贴屏幕边，过冲会露出底缝），
            // 淡入淡出仍是等长 tween。
            enter = slideInVertically(
                animationSpec = Motion.sheetSlide(),
                initialOffsetY = { fullHeight -> fullHeight }
            ) + fadeIn(
                animationSpec = MotionFade.alpha(MotionFade.enter)
            ),
            exit = slideOutVertically(
                animationSpec = Motion.sheetSlide(),
                targetOffsetY = { fullHeight -> fullHeight }
            ) + fadeOut(
                animationSpec = MotionFade.alpha(MotionFade.enter)
            ),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            BottomNavBar(
                currentTab = currentTab,
                onSelect = { selectTab(it) },
                showLibraryTab = enabledLibraries.isNotEmpty(),
                backdrop = pageBackdrop
            )
        }
    } // close Box
}

/**
 * 底部导航根页面【平级切换】：四个 tab 都以「home」为唯一锚点（不依赖
 * findStartDestination——start 恒定是 home，物理上也就是栈底）。
 * - popUpTo("home") 先把当前页上方的一切弹回 home（saveState 保留子页状态），
 *   保证栈底唯一、home 永不重复入栈；
 * - 点「首页」时 home 一定是当前栈顶 ⇒ launchSingleTop 命中（同页不重入），
 *   直接把用户带回栈底本身——不会产生可返回的子页，也就没有预测性返回手势。
 *
 * 返回键的"平级＝退出"语义由 [BackHandler] 在根页拦截实现（见 AppNavigation）。
 */
fun NavController.navigateToTab(route: String) {
    navigate(route) {
        // 根 tab 平级切换：不保存/恢复页面状态。
        // saveState/restoreState 会让上一页（如首页品牌栏）在状态恢复后残留子组合，
        // 造成“首页⇄我的文章”切换时标题残影重叠；去掉后切走即彻底销毁页面，无残留。
        popUpTo("home") {
            inclusive = false
            saveState = false
        }
        launchSingleTop = true
        restoreState = false
    }
}
