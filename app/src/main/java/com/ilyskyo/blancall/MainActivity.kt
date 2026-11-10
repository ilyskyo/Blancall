// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.ilyskyo.blancall.data.ai.AiReplyNotifier
import com.ilyskyo.blancall.notification.NotificationHelper
import com.ilyskyo.blancall.notification.PracticeLiveUpdate
import com.ilyskyo.blancall.notification.ReminderWorker
import com.ilyskyo.blancall.ui.common.ProvideWindowSizeClass
import com.ilyskyo.blancall.ui.navigation.AppNavigation
import com.ilyskyo.blancall.ui.navigation.NavigationDispatcher
import com.ilyskyo.blancall.ui.navigation.ShareTextDispatcher
import com.ilyskyo.blancall.ui.theme.ReminderPrefs
import com.ilyskyo.blancall.ui.theme.BlancallTheme
import com.ilyskyo.blancall.ui.theme.AppearanceStore
import com.ilyskyo.blancall.ui.theme.ThemeMode
import com.ilyskyo.blancall.ui.settings.SettingsSessionState
import com.ilyskyo.blancall.ui.common.Motion
import com.ilyskyo.blancall.ui.common.MotionFade
import androidx.compose.ui.platform.LocalView
import android.content.Context
import com.ilyskyo.blancall.ui.common.AppLocale
import kotlinx.coroutines.launch


class MainActivity : ComponentActivity() {
    /** 通知权限被拒等场景下向用户展示的提示信息（null 表示无提示） */
    private val errorMessage = mutableStateOf<String?>(null)

    /** Android 13+ 通知权限请求 */
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            // 权限已授予，补调度提醒（WorkManager 未初始化等异常场景不应崩 App）
            safeScheduleIfMissing()
        } else {
            // 权限被拒：提示用户提醒功能将不可用
            errorMessage.value = getString(R.string.notification_permission_required)
        }
    }

    /**
     * 首帧是否真的画上屏。用 @Volatile 普通字段而不是 Compose 状态：它只被启动屏的条件轮询读取，
     * 不需要（也不应该）触发任何重组。
     */
    @Volatile
    private var firstFrameDrawn = false

    /** 启动屏最长滞留时间：兜底放行，宁可闪一下也不要把用户永久关在启动屏里 */
    private val keepOnScreenMaxMs = 1_500L

    /**
     * 安全补调度：捕获 WorkManager 未初始化等异常，避免主流程崩溃。
     *
     * 这里刻意用 [ReminderWorker.scheduleIfMissing] 而不是 REPLACE 重排：
     * 回到前台时若有一条被系统推迟、尚未执行的当日提醒，直接重排会把它改成下一次，
     * 当天这次就静默消失了（20:00 的提醒被 Doze 推到 20:30，用户一开 App 就丢）。
     */
    private fun safeScheduleIfMissing() {
        lifecycleScope.launch {
            runCatching { ReminderWorker.scheduleIfMissing(this@MainActivity) }
        }
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun attachBaseContext(newBase: Context) {
        // 13 以下的界面语言靠这里注入：把偏好里的 tag 写进配置后再交给系统。
        // 13+ 由框架自己处理，wrap() 原样返回，两套来源不会打架。
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    /**
     * 按 App 内明暗偏好挑一版启动底色。
     *
     * 为什么不能只靠资源限定符：`windowBackground` 在 Compose 读到偏好之前就已生效，
     * `values-night` 只跟系统夜间走。于是「手动深色 + 系统浅色」必闪白帧，
     * 「手动浅色 + 系统夜间」必闪黑帧 —— 两个方向都得在运行时 setTheme 解决。
     */
    private fun applySplashTheme() {
        val mode = AppearanceStore.state.value.themeMode
        val systemDark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val dark = when (mode) {
            ThemeMode.SYSTEM -> systemDark
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
        }
        setTheme(
            if (dark) R.style.Theme_Blancall_Splash_Dark
            else R.style.Theme_Blancall_Splash_Light
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 会话级界面状态复位：设置页赞赏区的「隐藏该区域」只在本次运行有效，
        // 重新打开软件就该恢复显示。这里以 savedInstanceState == null 判定"真正的重新启动"，
        // 系统因配置变化（主题、深色模式等）重建 Activity 时不清，免得用户刚藏好又冒出来。
        if (savedInstanceState == null) SettingsSessionState.donationHidden = false

        // 启动底色按**App 内**明暗偏好先定好：windowBackground 在 Compose 读到偏好
        // 之前就已经生效，资源限定符只跟「系统夜间」走 —— 手动深色 + 系统浅色时
        // 冷启动会先闪一帧白。setTheme 必须在 super.onCreate 之前。
        applySplashTheme()

        // 安装启动屏：在 setContent 之前调用，保证第一帧即显示与主页一致的底色，消除白屏
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)

        // 首帧没画好之前不退场：否则撤掉启动屏之后是一帧空底色，用户读成"闪了两下"。
        // 别把下面那条时限当保险：这个条件只在启动屏自己重绘时被轮询，实测模拟器首帧要 6.9s，
        // 时限 1.5s 早过了画面却仍停在启动屏 —— 真出现"永远停在启动屏"时该查的是首帧为什么没到，
        // 条件轮询救不了那种卡死。时限只在启动屏本来就在动的时候起作用。
        val releaseDeadline = android.os.SystemClock.elapsedRealtime() + keepOnScreenMaxMs
        splash.setKeepOnScreenCondition {
            !firstFrameDrawn && android.os.SystemClock.elapsedRealtime() < releaseDeadline
        }
        // 退场：整屏淡出后再撤掉启动屏。图标是这层视图的子节点，淡整屏就等于淡图标。
        // 不要碰 info.iconView：API 31+ 上它在启动屏没有配置 windowSplashScreenAnimatedIcon 时
        // 直接抛 NullPointerException（崩在 SplashScreenViewProvider$ViewImpl31.getIconView），
        // 不是返回 null —— 实测两版都因此崩在冷启动，runCatching 之外别无他法，索性不用。
        // 减动效下时长为 0：直接淡完 remove，绝不为播动画而延后撤销。
        splash.setOnExitAnimationListener { info ->
            val duration = if (Motion.reduced) 0L else MotionFade.splashExit.toLong()
            info.view.animate().alpha(0f).setDuration(duration)
                .withEndAction { info.remove() }
                .start()
        }

        // ThemeManager / AppPrefs / ReminderPrefs / NotificationHelper
        // 已移至 BlancallApp.onCreate 统一初始化，保证 Worker 进程也可用

        enableEdgeToEdge()

        // 处理通知点击跳转 / 系统分享文本
        handleNotificationIntent(intent)
        handleShareIntent(intent)

        setContent {
            // 窗口尺寸类别：随窗口大小实时变化（旋转、分屏、折叠展开均会更新），
            // 供全树按 Compact / Medium / Expanded 决定布局（网格列数、限宽、导航形态）。
            val windowSizeClass = calculateWindowSizeClass(this)

            ProvideWindowSizeClass(windowSizeClass) {
                BlancallTheme {
                    val snackbarHostState = remember { SnackbarHostState() }
                    val msg by errorMessage

                    // 首帧真的上屏之后再放行启动屏。View.post 排在当前这次遍历之后，
                    // 比 LaunchedEffect / SideEffect 更接近"用户已经看见内容"这个事实。
                    val composeView = LocalView.current
                    LaunchedEffect(Unit) { composeView.post { firstFrameDrawn = true } }

                    // errorMessage 变化时弹出 Snackbar
                    LaunchedEffect(msg) {
                        val current = msg ?: return@LaunchedEffect
                        snackbarHostState.showSnackbar(current)
                        errorMessage.value = null
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                    ) {
                        AppNavigation()

                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }
        }

        // 如果提醒已开启，请求通知权限 / 调度提醒
        if (ReminderPrefs.enabled) {
            requestNotificationPermissionIfNeeded()
        }
    }

    override fun onStart() {
        super.onStart()
        // 回到前台即撤掉「练习进行中」的岛卡；再次退后台会按最新进度重发
        PracticeLiveUpdate.onAppForegrounded()
    }

    override fun onStop() {
        // 先让通知侧存档再上岛（异步写盘）；此刻练习页仍登记着会话，返回键离开时不会走到这里
        PracticeLiveUpdate.onAppBackgrounded()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // 用户可能在系统设置中重新开启了通知权限，回到 App 时补调度
        if (ReminderPrefs.enabled && hasNotificationPermission()) {
            safeScheduleIfMissing()
        }
        // 到期数/每日一句在后台可能已跨天：回前台主动刷一次小组件（系统轮询已关闭）
        lifecycleScope.launch {
            runCatching {
                com.ilyskyo.blancall.widget.BlancallWidgetRefresh.request(this@MainActivity)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
        handleShareIntent(intent)
    }

    /**
     * 系统分享（ACTION_SEND text/plain）：把文本交给确认页。
     *
     * 这里只转发、不解析、不入库：脏文本必须在确认页由用户看过再决定。
     * 也接受 ACTION_PROCESS_TEXT（文本选择菜单），但只在用户显式选中本应用时触发。
     */
    private fun handleShareIntent(intent: android.content.Intent?) {
        if (intent == null) return
        val isSend = intent.action == android.content.Intent.ACTION_SEND
        val isProcessText = intent.action == android.content.Intent.ACTION_PROCESS_TEXT
        if (!isSend && !isProcessText) return
        if (intent.type != null && !intent.type.orEmpty().startsWith("text/")) return
        val text = intent.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT)?.toString()
            ?: intent.getCharSequenceExtra(android.content.Intent.EXTRA_PROCESS_TEXT)?.toString()
        // 消费掉：Activity 因字体/密度等重建或进程恢复时会再次 onCreate，
        // 同一份分享文本不能再弹一次确认页。
        intent.removeExtra(android.content.Intent.EXTRA_TEXT)
        intent.removeExtra(android.content.Intent.EXTRA_PROCESS_TEXT)
        if (!text.isNullOrBlank()) ShareTextDispatcher.submit(text)
    }

    /**
     * 解析通知点击 Intent，通过 NavigationDispatcher 桥接到 Compose 导航
     */
    private fun handleNotificationIntent(intent: android.content.Intent?) {
        val navAction = intent?.getStringExtra(NotificationHelper.EXTRA_NAV_ACTION) ?: return
        val articleId = intent.getLongExtra(NotificationHelper.EXTRA_ARTICLE_ID, -1L)
        val aiSessionId = intent.getLongExtra(AiReplyNotifier.EXTRA_SESSION_ID, -1L)
        // 立刻消费掉导航 extra：Activity 重建/进程恢复时同一份 Intent 会再次进入这里，
        // 不清就会被重复导航（用户刚离开练习页又被拽回去）。
        intent.removeExtra(NotificationHelper.EXTRA_NAV_ACTION)
        intent.removeExtra(NotificationHelper.EXTRA_ARTICLE_ID)
        intent.removeExtra(AiReplyNotifier.EXTRA_SESSION_ID)

        // 应用还停在同一个练习页（通知就是退后台时挂上的）：点击只是把任务带回前台。
        // 此时再 navigate 会在返回栈上压一层一模一样的练习页，返回键要按两次才出得去。
        if (navAction == NotificationHelper.NAV_RESUME_PRACTICE &&
            PracticeLiveUpdate.hasActiveSession(articleId)
        ) return

        // 用 NotificationHelper 里的常量，不写裸字符串：通知塞的是什么、这里就得认什么，
        // 两边各写一份字面量时，改了一边就会**静默**退回首页（用户点了通知落在首页，看不出是 bug）。
        val route = when (navAction) {
            NotificationHelper.NAV_PRACTICE ->
                if (articleId > 0) "practice/$articleId" else "home"
            // 练习进行中：resume=true 才会从 practice_state 恢复答题现场，而不是重新开始
            NotificationHelper.NAV_RESUME_PRACTICE ->
                if (articleId > 0) "practice/$articleId?resume=true" else "home"
            NotificationHelper.NAV_SENTENCE_CARDS -> "sentence_cards"
            NotificationHelper.NAV_STUDY_TASK ->
                if (articleId > 0) "study_task/$articleId" else "study_flow"
            // AI 回复完成通知：直达对应会话，继续追问或查看完整回复
            AiReplyNotifier.NAV_AI_RESUME ->
                if (aiSessionId > 0) "ai_resume/$aiSessionId" else "home"
            // 旧版本发出去的通知里可能还留着这个值（PendingIntent 会在系统里存很久），保留映射
            "statistics" -> if (articleId > 0) "statistics/$articleId" else "overview"
            else -> "home"
        }
        NavigationDispatcher.navigate(route)
    }

    /**
     * Android 13+ 需要动态请求通知权限
     */
    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                // 权限已有，补调度
                safeScheduleIfMissing()
            }
        } else {
            // Android 12 及以下无需动态权限
            safeScheduleIfMissing()
        }
    }

    /** 当前是否已持有通知权限（Android 12 及以下默认为 true） */
    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }
}
