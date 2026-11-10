// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import com.ilyskyo.blancall.algorithm.FsrsEngine
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.data.ai.AiReplyNotifier
import com.ilyskyo.blancall.data.repository.ArticleRepository
import com.ilyskyo.blancall.data.repository.FsrsStateStore
import com.ilyskyo.blancall.data.repository.HomeLayoutStore
import com.ilyskyo.blancall.data.repository.RecordRepository
import com.ilyskyo.blancall.data.repository.TagStore
import com.ilyskyo.blancall.notification.NotificationHelper
import com.ilyskyo.blancall.notification.PracticeLiveUpdate
import com.ilyskyo.blancall.ui.theme.AppPrefs
import com.ilyskyo.blancall.ui.theme.ReminderPrefs
import com.ilyskyo.blancall.ui.theme.ThemeManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

/**
 * 自定义 Application：统一在进程启动时初始化全局单例偏好。
 *
 * 关键点：ReminderWorker 可能由 WorkManager 在独立进程调度，
 * 若不在每个进程入口初始化 ReminderPrefs，将导致 prefs 未初始化、
 * 提醒读取失败而永久失效。这里在 onCreate 中统一初始化，
 * 保证主进程与 Worker 进程都能拿到可用的 Prefs。
 */
class BlancallApp : Application() {

    /**
     * 26–32 的应用内语言只注入 Activity 的 resources 时，通知/小组件/Worker 仍读系统语言。
     * 这里把 Application 的 base context 也包一次；33+ 由框架 per-app locale 负责，wrap 原样返回。
     */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(com.ilyskyo.blancall.ui.common.AppLocale.wrap(base))
    }

    // 保存系统默认崩溃处理器（设置自己的之后 get 会返回自己，必须先保存）
    private val originalUncaughtHandler: Thread.UncaughtExceptionHandler? =
        Thread.getDefaultUncaughtExceptionHandler()

    override fun onCreate() {
        super.onCreate()
        // 33+ 首次启动：把 Android 12 时代只写在本地偏好里的语言 tag 迁进框架，
        // 否则系统升级后界面会静默回到系统语言。
        runCatching { com.ilyskyo.blancall.ui.common.AppLocale.migrateLegacyTag(this) }

        // 开发期主线程 IO / 资源泄漏检测：仅 debug 生效（penaltyLog 只打日志，不改变发布行为）
        // 用 ApplicationInfo 标志判断而非 BuildConfig：AGP 8 默认不生成 BuildConfig，无需为此开启 buildConfig 特性
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectAll()
                    .penaltyLog()
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectAll()
                    .penaltyLog()
                    .build()
            )
        }

        // 全局崩溃日志：写入 filesDir/crash.log，闪退后可从文件定位真实根因
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val logFile = java.io.File(filesDir, "crash.log")
                // 上限 256KB：崩溃日志无上限会随长期使用持续膨胀、白占用户存储。
                // 超限时只保留最近一半内容（崩溃路径上读这点数据代价可接受）。
                val maxBytes = 256 * 1024L
                if (logFile.length() > maxBytes) {
                    val tail = logFile.readText().takeLast((maxBytes / 2).toInt())
                    logFile.writeText("(较早日志已截断)\n$tail")
                }
                logFile.appendText(
                    "\n=== ${System.currentTimeMillis()} ===\n线程: ${thread.name}\n" +
                        android.util.Log.getStackTraceString(throwable) + "\n"
                )
            } catch (_: Exception) { }
            // 保持系统默认崩溃行为（进程终止）
            originalUncaughtHandler?.uncaughtException(thread, throwable)
        }

        // 主题偏好（StateFlow 初始值需要从磁盘读取）
        ThemeManager.init(this)

        // pdfbox-android 资源加载器：glyphlist 等字体映射资源打包在 assets 中，
        // 必须先注册 AssetManager，否则首次文本提取会因 GlyphList not found 崩溃
        try {
            PDFBoxResourceLoader.init(this)
        } catch (_: Exception) { }
        // 应用偏好（predictiveBack / accentColor / emoji 等）
        AppPrefs.init(this)
        // AI 对话 / 联网搜索 多配置存储（SharedPreferences + JSON，Key 以 SecurePrefs 密文落盘）
        AiConfigStore.init(this)
        // AI 回复完成通知：建高优先级渠道 + 注册前后台跟踪（从 Application 起算，避免漏掉首个 onStart）
        AiReplyNotifier.init(this)
        // FSRS 智能调度：按「复习频率」设置加载目标留存率（默认 90% 标准记忆）
        FsrsEngine.configure(
            FsrsEngine.DEFAULT_PARAMS,
            FsrsEngine.retentionForTemplate(AppPrefs.reviewTemplateId)
        )
        // 提醒偏好（enabled / hour / minute / frequency / streak）
        ReminderPrefs.init(this)

        // 通知渠道（创建幂等，重复调用安全）
        NotificationHelper.createChannel(this)

        // 练习进行中通知：退后台自动存档 + Android 16 Live Updates（各家灵动岛）
        PracticeLiveUpdate.init(this)

        // 后台预热 FSRS 状态单例：getInstance 内部 load() 会同步读盘，
        // 提前在后台线程触发，避免首页首帧在主线程阻塞读 fsrs_state.json。
        //
        // 目录必须在**启动后台线程之前**先解析一次：ContextImpl 第一次 getFilesDir()
        // 会同步创建并校验私有目录，若留给首帧组合期（HomeScreen 的 remember）执行，
        // 会与这条预热线程争同一把 Context 锁 —— 实测模拟器首帧 DiskReadViolation 2.2s。
        // 这里在启动屏仍可见时完成一次，之后所有页面拿到的都是已缓存路径。
        val appFilesDir = filesDir
        kotlin.concurrent.thread {
            try {
                // 首页首帧依赖的几份存储：文章库/练习记录各自在 getInstance 里起加载线程，
                // 首页布局则是 remember 初始化时同步读盘。全部提前到这里触发，
                // 让读盘与启动屏重叠，首页组合时拿到的已是缓存。
                FsrsStateStore.getInstance(appFilesDir.resolve("fsrs_state.json").absolutePath)
                ArticleRepository.getInstance(appFilesDir.resolve("articles.json").absolutePath)
                RecordRepository.getInstance(appFilesDir.resolve("records.json").absolutePath)
                TagStore.getInstance(appFilesDir).snapshot()
                HomeLayoutStore.getInstance(appFilesDir).getCards()
            } catch (_: Exception) { }
        }
    }
}
