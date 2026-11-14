// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.settings

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape
import com.ilyskyo.blancall.ui.theme.isBlancallDark
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.ilyskyo.blancall.ui.common.AdaptiveChipRow
import com.ilyskyo.blancall.ui.common.AppIcon
import com.ilyskyo.blancall.ui.common.AppLocale

import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import com.ilyskyo.blancall.ui.common.AppIconKind
import com.ilyskyo.blancall.ui.common.BlancallAlertDialog
import com.ilyskyo.blancall.ui.common.DeleteConfirmDialog
import com.ilyskyo.blancall.ui.common.GlassDropdownMenu
import com.ilyskyo.blancall.ui.common.GlassMenuItem
import com.ilyskyo.blancall.ui.common.HapticTier
import com.ilyskyo.blancall.ui.common.rememberHaptic
import com.ilyskyo.blancall.ui.common.GlassButton
import com.ilyskyo.blancall.ui.common.GlassCard
import com.ilyskyo.blancall.ui.common.GlassSwitch
import com.ilyskyo.blancall.ui.common.Motion
import com.ilyskyo.blancall.ui.common.StateSwap
import com.ilyskyo.blancall.ui.common.MotionFade
import com.ilyskyo.blancall.ui.common.LocalIsLargeScreen
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ilyskyo.blancall.MainActivity
import com.ilyskyo.blancall.R
import com.ilyskyo.blancall.algorithm.ReviewTemplate
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.data.backup.BackupManager
import com.ilyskyo.blancall.data.repository.InkStore
import com.ilyskyo.blancall.data.repository.RecordRepository
import com.ilyskyo.blancall.data.model.PracticeRecord
import com.ilyskyo.blancall.data.backup.LearningDataReloader
import com.ilyskyo.blancall.notification.NotificationHelper
import com.ilyskyo.blancall.notification.ReminderNotifications
import com.ilyskyo.blancall.notification.ReminderPlan
import com.ilyskyo.blancall.notification.ReminderSchedule
import com.ilyskyo.blancall.notification.ReminderWorker
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.common.PressTier
import com.ilyskyo.blancall.ui.common.pressClick
import com.ilyskyo.blancall.ui.theme.AccentPresets
import com.ilyskyo.blancall.ui.theme.AppPrefs
import com.ilyskyo.blancall.ui.theme.ReminderFrequency
import com.ilyskyo.blancall.ui.theme.ReminderPrefs
import com.ilyskyo.blancall.ui.theme.ThemeManager
import com.ilyskyo.blancall.ui.theme.ThemeMode
import com.ilyskyo.blancall.ui.theme.AppearanceSnapshot
import com.ilyskyo.blancall.ui.theme.AppearanceStore
import com.ilyskyo.blancall.ui.common.GlassModalBottomSheet
import com.ilyskyo.blancall.ui.tag.TagColorPicker
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.roundToInt
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.util.Date
import java.util.Locale

/**
 * 语言名用固定字形渲染。
 *
 * 为什么不能只靠 localeList：部分 OEM 的字体栈不消费 Paint.textLocales（HyperOS 实测），
 * 汉字字形由应用配置语言选中的字体族决定 —— 日语界面下「繁體中文」会变成日文字形，
 * 每次切换界面语言都会跟着变。这里给每个语言名指定固定的内置子集字体，
 * 不受界面语言与系统字体影响。「跟随系统」不是语言名、而是随界面本地化的文案，
 * 保持继承界面语言。
 */
private fun localeNameStyle(choice: AppLocale, base: TextStyle): TextStyle =
    if (choice == AppLocale.FollowSystem) base
    else base.copy(fontFamily = FontFamily(Font(languageLabelFontRes(choice))))

/**
 * 设置页当前该呈现哪一种形态 —— [StateSwap] 的 targetState。
 *
 * 三态合一：紧凑顶层 / 完整布局 / 某一组的二级页。带 groupId 而不是枚举，
 * 与 rememberSaveable 那份状态同源，转屏重建后两处不会各说各话。
 */
private data class SettingsScreenKey(val compact: Boolean, val groupId: String?)

@Composable
fun SettingsScreen(navController: NavController) {
    val themeMode by ThemeManager.themeMode.collectAsState()
    // 首页副标题编辑弹窗（首页品牌栏收起时也可从这里修改）
    var showSubtitleDialog by remember { mutableStateOf(false) }
    val homeSubtitle by AppPrefs.subtitleFlow.collectAsState()

    // ── 学习数据一键备份/恢复 ──
    val backupContext = LocalContext.current
    val backupResources = LocalResources.current
    val backupScope = rememberCoroutineScope()
    // 待确认的导入文件（选定后先弹覆盖确认，确认才落盘）
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    // 导入成功后的重启提示；非空即弹窗
    var backupRestartMessage by remember { mutableStateOf<String?>(null) }
    // ── 练习记录体积可见性（审计 2.2-15）──
    // records.json 是无界追加的学习档案：用户看不到它有多大，也就无从判断该不该归档。
    // 这里只做「可见性 + 超预算提示」，不做任何静默淘汰 —— 删用户的学习记录必须由用户自己发起。
    val recordsFile = remember { File(backupContext.filesDir, "records.json") }
    // null = 还没有记录文件（新装/刚清过）：这时不该显示「当前 0 B」，
    // 那会被读成「有记录但很小」，而事实是「还没有记录」。
    var recordsSizeBytes by remember { mutableStateOf<Long?>(null) }
    // 刷新触发器必须是**数据版本**，不能借某条 UI 文案当 key：早先挂在 backupRestartMessage 上，
    // 语义是错位的（改文案会触发重算、数据变了不一定触发），而且练完一轮回到设置页时体积根本不更新。
    // 导入备份会整体替换文件，所以导入成功时 +1 就够覆盖真正的变化。
    var recordsVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(recordsVersion) {
        recordsSizeBytes = withContext(Dispatchers.IO) {
            if (recordsFile.exists()) recordsFile.length() else null
        }
    }

    // ── 赞赏区（会话级隐藏 + 保存赞赏码）──
    val donationContext = LocalContext.current
    var showDonationMenu by remember { mutableStateOf(false) }
    // 保存完成后的结果目录；非空即弹「保存成功」弹窗
    var donationSavedDir by remember { mutableStateOf<String?>(null) }
    // 保存动作的触发计数：权限回调与直接保存都汇到这一条路径，避免两处逻辑分叉
    var donationSaveTrigger by remember { mutableIntStateOf(0) }
    val donationSavePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) donationSaveTrigger++
        else Toast.makeText(
            donationContext, R.string.donation_save_failed, Toast.LENGTH_SHORT
        ).show()
    }
    LaunchedEffect(donationSaveTrigger) {
        if (donationSaveTrigger == 0) return@LaunchedEffect
        val dir = withContext(Dispatchers.IO) { saveDonationQrToGallery(donationContext) }
        if (dir != null) donationSavedDir = dir
        else Toast.makeText(
            donationContext, R.string.donation_save_failed, Toast.LENGTH_SHORT
        ).show()
    }
    // 发起保存。Android 9 及以下写公共相册需要存储权限，先申请；Android 10+ 走 MediaStore 无需权限。
    val startSaveDonationQr: () -> Unit = {
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                donationContext, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            donationSavePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            donationSaveTrigger++
        }
    }

    // ── 备份导出：先勾选要带走的数据类别，再让用户选文件 ──
    // 页面一打开就统计体积会白读一遍全库，所以只在面板打开时（IO 线程）算，算完再展示。
    var backupPickerVisible by remember { mutableStateOf(false) }
    var backupSelection by remember { mutableStateOf<Set<BackupManager.Group>>(emptySet()) }
    var pendingBackupGroups by remember { mutableStateOf<Set<BackupManager.Group>>(emptySet()) }
    var backupSelectionInitialized by remember { mutableStateOf(false) }
    val backupStats by produceState(
        initialValue = emptyList<BackupManager.GroupStat>(),
        key1 = backupPickerVisible,
    ) {
        if (!backupPickerVisible) return@produceState
        value = withContext(Dispatchers.IO) { BackupManager.stats(backupContext.filesDir) }
    }
    LaunchedEffect(backupPickerVisible, backupStats) {
        if (backupPickerVisible && !backupSelectionInitialized && backupStats.isNotEmpty()) {
            // 默认勾选「有数据且非隐私类」的类目：AI 历史体积大且含全文对话，默认不带
            backupSelection = backupStats
                .filter { it.files > 0 && it.group in BackupManager.Group.defaultSelection() }
                .mapTo(mutableSetOf()) { it.group }
            backupSelectionInitialized = true
        }
    }
    LaunchedEffect(backupPickerVisible) {
        // 面板每次关闭都复位，下次打开重新按默认勾选（而不是沿用上次的临时选择）
        if (!backupPickerVisible) backupSelectionInitialized = false
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            backupScope.launch {
                val failure = withContext(Dispatchers.IO) {
                    runCatching {
                        backupContext.contentResolver.openOutputStream(uri)?.use { out ->
                            BackupManager.exportZip(
                                backupContext.filesDir, out, pendingBackupGroups,
                            )
                        } ?: throw BackupManager.BackupError.CannotWrite()
                    }.exceptionOrNull()
                }
                Toast.makeText(
                    backupContext,
                    if (failure == null) backupResources.getString(R.string.backup_export_done)
                    else backupResources.getString(
                        R.string.backup_export_failed, backupErrorMessage(backupContext, failure)
                    ),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
    if (backupPickerVisible) {
        BackupPickerSheet(
            stats = backupStats,
            selected = backupSelection,
            onToggle = { g ->
                backupSelection = if (g in backupSelection) backupSelection - g else backupSelection + g
            },
            onSelectAll = {
                backupSelection = backupStats.filter { it.files > 0 }
                    .mapTo(mutableSetOf()) { it.group }
            },
            onClearAll = { backupSelection = emptySet() },
            onExport = {
                pendingBackupGroups = backupSelection
                backupPickerVisible = false
                backupScope.launch {
                    // 等 sheet 退场一帧再拉起系统文件选择器：同帧创建另一个窗口时，
                    // 部分 ROM 会把 chooser 顶掉（项目里已有同类踩坑记录）
                    kotlinx.coroutines.delay(90)
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                    backupExportLauncher.launch("blancall_backup_$stamp.zip")
                }
            },
            onDismissRequest = { backupPickerVisible = false },
        )
    }

    // ── 「导出并归档旧记录」（审计 2.2-15）：确认 → 选文件 → 导出成功后才裁剪 ──
    // 两步之间任何一步失败都不删数据：宁可归档不成，不可静默淘汰用户履历。
    val archiveRecordRepo = remember { RecordRepository.getInstance(recordsFile.absolutePath) }
    var archiveDialogVisible by remember { mutableStateOf(false) }
    var archiveCandidateCount by remember { mutableIntStateOf(0) }
    var pendingArchive by remember { mutableStateOf<List<PracticeRecord>?>(null) }
    val recordsArchiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val toArchive = pendingArchive
        pendingArchive = null
        if (uri == null || toArchive == null) return@rememberLauncherForActivityResult
        backupScope.launch {
            val failure = withContext(Dispatchers.IO) {
                runCatching {
                    backupContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(archiveRecordRepo.archiveJson(toArchive).toByteArray(Charsets.UTF_8))
                    } ?: throw BackupManager.BackupError.CannotWrite()
                    // 导出成功后才裁剪；上面任何一步失败都会走 catch，一条都不删
                    archiveRecordRepo.removeByIds(toArchive.map { it.id }.toSet())
                }.exceptionOrNull()
            }
            if (failure == null) {
                recordsVersion++
                Toast.makeText(
                    backupContext,
                    backupResources.getString(com.ilyskyo.blancall.R.string.data_archive_done, toArchive.size),
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(
                    backupContext,
                    backupResources.getString(com.ilyskyo.blancall.R.string.data_archive_failed),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            // 底部系统导航条让位（与导入/阅读等子页面一致）：缺少它时设置页
            // 滚动内容会伸到导航条区域之下，底部露出一段白区且内容被截断。
            .navigationBarsPadding()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp)
        ) {
        // ── 布局双态（渐进式披露）──
        // 紧凑 = 1 级概览 + 通用 2 级详情页；完整 = 现有分区原样平铺（逐字保留，老用户的安全区）。
        // 双态的意义：展开态承担「原位保护」（NN/g Spatial Memory 要求常用区在原位留副本），
        // 收起态承担「两级结构 + 搜索」（Android 官方对 15+ 项设置的要求），两者不冲突。
        val compactLayout by AppPrefs.settingsCompactFlow.collectAsState()
        val layoutHintSeen by AppPrefs.settingsLayoutHintSeenFlow.collectAsState()
        // 当前打开的是哪一组；null = 1 级（概览 / 完整布局）。完整布局下恒为 null。
        // 存 id 而不是枚举本身：rememberSaveable 只认可序列化类型，转屏 / 分屏重建后
        // 才还能停在原来那一页（平板上分屏拖动分隔线会反复重建 Activity）。
        var activeGroupId by rememberSaveable { mutableStateOf<String?>(null) }
        val activeGroup = activeGroupId?.let { id ->
            SettingsGroup.entries.firstOrNull { it.name == id }
        }
        // 搜索词提到页面这一级：进出二级页时概览整体离开组合，留在概览内部会丢 ——
        // 返回后搜索框空着、列表却还是筛选后的样子，用户得重输一遍（Baymard 点过的失效模式）。
        var overviewQuery by rememberSaveable { mutableStateOf("") }
        // 两种形态各记各的滚动位置：切过去还能回到自己上次停的地方（空间记忆），
        // 也不会因为另一种形态更短而被夹到顶部去。
        val overviewScroll = rememberScrollState()
        val expandedScroll = rememberScrollState()
        // 每组都从顶部进入：remember(activeGroup) 换组即新建状态，天然回到 0 且不闪一帧
        val detailScroll = remember(activeGroup) { ScrollState(0) }
        // 切换只改状态：转场交给下面那个 StateSwap（进出各两百毫秒的交叉淡出）
        val switchLayout: (Boolean) -> Unit = { toCompact ->
            if (toCompact != compactLayout) {
                activeGroupId = null
                AppPrefs.settingsCompact = toCompact
            }
        }
        // 二级页里的系统返回键先回 1 级，不能直接退出设置页（Baymard：子页返回「2 steps back」是头号翻车）
        BackHandler(enabled = activeGroup != null) { activeGroupId = null }

        // 顶部返回按钮 + 标题
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onClick = {
                if (activeGroup != null) activeGroupId = null else navController.popBackStack()
            })
            Spacer(Modifier.width(12.dp))
            // 标题区同时是长按热区（48dp 高、占满剩余宽度）。
            // 只留长按这一个入口是用户 2026-11-13 的决定（撤掉胶囊与双击）；
            // 读屏用户走 semantics 上的 onLongClick 动作，不必真的按住不放。
            val toggleLabel = stringResource(
                if (compactLayout) com.ilyskyo.blancall.R.string.settings_layout_full
                else com.ilyskyo.blancall.R.string.settings_layout_compact
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .pointerInput(Unit) {
                        detectTapGestures(onLongPress = { switchLayout(!compactLayout) })
                    }
                    .semantics {
                        onLongClick(label = toggleLabel) {
                            switchLayout(!compactLayout)
                            return@onLongClick true
                        }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = activeGroup?.let { settingsGroupTitle(it) }
                        ?: stringResource(com.ilyskyo.blancall.R.string.settings),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        // 两态交叉淡出：新旧两份同时在场两百毫秒，换来的是**没有空白帧**。
        // 单棵树原地换形态一定会有空档 —— 换形态那一帧的耗时被动画时钟一口吃掉，
        // 慢机器上看到的就是「白了一下」。这里宁可多背一份组合，也不要那一闪。
        StateSwap(
            targetState = SettingsScreenKey(compact = compactLayout, groupId = activeGroupId),
            label = "settingsLayout",
            modifier = Modifier.weight(1f)
        ) { key ->
            val showSection: (SettingsGroup) -> Boolean = { group -> !key.compact || key.groupId == group.name }
            val sectionTitlesVisible = key.groupId == null

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(
                        when {
                            key.groupId != null -> detailScroll
                            key.compact -> overviewScroll
                            else -> expandedScroll
                        }
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1 级概览（只在紧凑布局的顶层出现；完整布局与二级页都直接摊开各自的分区）
                if (key.compact && key.groupId == null) {
                    SettingsCompactOverview(
                        query = overviewQuery,
                        onQueryChange = { overviewQuery = it },
                        hintVisible = !layoutHintSeen,
                        onDismissHint = { AppPrefs.markSettingsLayoutHintSeen() },
                        onOpenGroup = { group -> activeGroupId = group.name }
                    )
                }

                if (showSection(SettingsGroup.APPEARANCE)) {
                    // ── 外观 ──
                    SettingsSectionTitle(R.string.appearance, visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.padding(4.dp)) {
                            // 浅色米黄底色开关（深色模式始终纯黑，不受此开关影响）
                            val lightBeige by AppPrefs.lightBeigeBackgroundFlow.collectAsState()

                            // 主题模式：固定 3 行列表（与米黄底色开关无关）
                            OptionRow(
                                label = stringResource(com.ilyskyo.blancall.R.string.theme_light),
                                selected = themeMode == ThemeMode.LIGHT,
                                onClick = { ThemeManager.setThemeMode(ThemeMode.LIGHT) }
                            )
                            OptionDivider(
                                faded = themeMode == ThemeMode.LIGHT || themeMode == ThemeMode.DARK
                            )
                            OptionRow(
                                label = stringResource(com.ilyskyo.blancall.R.string.theme_dark),
                                selected = themeMode == ThemeMode.DARK,
                                onClick = { ThemeManager.setThemeMode(ThemeMode.DARK) }
                            )
                            OptionDivider(
                                faded = themeMode == ThemeMode.DARK || themeMode == ThemeMode.SYSTEM
                            )
                            OptionRow(
                                label = stringResource(com.ilyskyo.blancall.R.string.theme_system),
                                selected = themeMode == ThemeMode.SYSTEM,
                                onClick = { ThemeManager.setThemeMode(ThemeMode.SYSTEM) }
                            )

                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            // ── 界面语言 ──
                            // 语言名用各自语言的写法（见 AppLocale 注释）：切换入口若跟着当前语言走，
                            // 换错一次就找不到回来的那一项。「跟随系统」是模式不是语言，跟着界面走。
                            // 13 以上走框架 LocaleManager，13 以下走本地 tag + attachBaseContext 注入，
                            // 两条通道都能切，所以不按版本设门。
                            // 七个选项不再整列摊在设置页里（那会占掉大半屏）：
                            // 点这一行就地弹出选项卡，选完立刻收起。
                            val localeContext = LocalContext.current
                            val currentLocale = AppLocale.current(localeContext)
                            // 语言字形是标题的「第五个字」：尺寸与间隙都按 sp 换算，
                            // 跟随系统字号一起缩放，否则大字号下会缩成一个小点。
                            val localeDensity = LocalDensity.current
                            val languageGlyphSize = with(localeDensity) { 18.sp.toDp() }
                            val languageGlyphWidth = languageGlyphSize * 28f / 24f
                            val languageGlyphGap = with(localeDensity) { 1.5.sp.toDp() }
                            // 字形视框中「文」的墨迹重心偏高约 0.8sp，与汉字正文视觉居中对齐时微微下沉
                            val languageGlyphDrop = with(localeDensity) { 0.8.sp.toDp() }
                            var showLocaleMenu by remember { mutableStateOf(false) }
                            val localeLabel: @Composable (AppLocale) -> String = { choice: AppLocale ->
                                if (choice == AppLocale.FollowSystem)
                                    stringResource(com.ilyskyo.blancall.R.string.theme_system) else choice.nativeName
                            }
                            Box {
                                Surface(
                                    onClick = { showLocaleMenu = true },
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            // 「文A」字形紧跟标题，当成第五个字：认语言入口靠图形不靠汉字，
                                            // 换成看不懂的语言时也能一眼找到这一行。
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(stringResource(com.ilyskyo.blancall.R.string.ui_language),
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurface)
                                                Spacer(Modifier.width(languageGlyphGap))
                                                AppIcon(
                                                    kind = AppIconKind.Language,
                                                    modifier = Modifier
                                                        .height(languageGlyphSize)
                                                        .width(languageGlyphWidth)
                                                        .offset(y = languageGlyphDrop),
                                                    tint = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Spacer(Modifier.height(2.dp))
                                            Text(stringResource(com.ilyskyo.blancall.R.string.ui_language_desc),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(end = 16.dp))
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(localeLabel(currentLocale),
                                                style = localeNameStyle(currentLocale, MaterialTheme.typography.labelMedium),
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                                GlassDropdownMenu(
                                    expanded = showLocaleMenu,
                                    onDismissRequest = { showLocaleMenu = false }
                                ) {
                                    AppLocale.entries.forEach { choice ->
                                        val picked = currentLocale == choice
                                        GlassMenuItem(
                                            onClick = {
                                                showLocaleMenu = false
                                                // 13+ 由框架重建，13 以下由 AppLocale.apply 自己 recreate
                                                AppLocale.apply(localeContext, choice)
                                            },
                                            label = {
                                                Text(localeLabel(choice),
                                                    style = localeNameStyle(choice, MaterialTheme.typography.bodyMedium),
                                                    color = MaterialTheme.colorScheme.onSurface)
                                            },
                                            trailing = {
                                                if (picked) AppIcon(
                                                    kind = AppIconKind.Check,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.beige_background), style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(stringResource(com.ilyskyo.blancall.R.string.beige_background_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 16.dp))
                                }
                                GlassSwitch(
                                    checked = lightBeige,
                                    onCheckedChange = { AppPrefs.lightBeigeBackgroundEnabled = it }
                                )
                            }

                            // 页面灰色底（默认关 = 与卡片同色，即旧版观感）；开启后底色深一档、卡片靠面差立起来。
                            // 存储语义仍是 flatBackground=true 表示「同色」，这里只把开关的极性倒过来：
                            // 用户理解的是「打开=灰底」，不是「关掉同色」。
                            val flatBackground by AppearanceStore.state.collectAsState()
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.flat_background),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(stringResource(com.ilyskyo.blancall.R.string.flat_background_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 16.dp))
                                }
                                GlassSwitch(
                                    checked = !flatBackground.flatBackground,
                                    onCheckedChange = { on ->
                                        AppearanceStore.update { it.copy(flatBackground = !on) }
                                    }
                                )
                            }

                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            // ── 界面字体（标题/正文族）──
                            // 内置霞鹜文楷与阅读页共用同一份 ttf，不额外增包体；
                            // 「系统衬线」在某些国产 ROM 上会退化成黑体，选内置楷体可绕开机型差异。
                            val appearance by AppearanceStore.state.collectAsState()
                            var showFontMenu by remember { mutableStateOf(false) }
                            val fontLabelRes = when (appearance.uiFont) {
                                AppearanceSnapshot.FONT_SANS -> com.ilyskyo.blancall.R.string.ui_font_sans
                                AppearanceSnapshot.FONT_XWWK -> com.ilyskyo.blancall.R.string.ui_font_xwwk
                                else -> com.ilyskyo.blancall.R.string.ui_font_serif
                            }
                            Box {
                                Surface(
                                    onClick = { showFontMenu = true },
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(com.ilyskyo.blancall.R.string.ui_font),
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurface)
                                            Text(stringResource(com.ilyskyo.blancall.R.string.ui_font_desc),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(end = 16.dp))
                                        }
                                        Text(stringResource(fontLabelRes),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                GlassDropdownMenu(
                                    expanded = showFontMenu,
                                    onDismissRequest = { showFontMenu = false }
                                ) {
                                    listOf(
                                        AppearanceSnapshot.FONT_SERIF to com.ilyskyo.blancall.R.string.ui_font_serif,
                                        AppearanceSnapshot.FONT_SANS to com.ilyskyo.blancall.R.string.ui_font_sans,
                                        AppearanceSnapshot.FONT_XWWK to com.ilyskyo.blancall.R.string.ui_font_xwwk,
                                    ).forEach { (value, labelRes) ->
                                        val picked = appearance.uiFont == value
                                        GlassMenuItem(
                                            onClick = {
                                                showFontMenu = false
                                                AppearanceStore.update { it.copy(uiFont = value) }
                                            },
                                            label = {
                                                Text(stringResource(labelRes),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface)
                                            },
                                            trailing = {
                                                if (picked) AppIcon(
                                                    kind = AppIconKind.Check,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            // ── 界面字号 ──
                            FontScaleSlider(current = appearance.uiFontScale)

                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            // ── 玻璃染色（液态玻璃是否吸取主题色）──
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.glass_tint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(stringResource(com.ilyskyo.blancall.R.string.glass_tint_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 16.dp))
                                }
                                GlassSwitch(
                                    checked = appearance.glassTint,
                                    onCheckedChange = { v -> AppearanceStore.update { it.copy(glassTint = v) } }
                                )
                            }

                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            // ── 导航栏液态玻璃开关（关闭后底部导航栏回退纯色底）──
                            val navGlass by AppPrefs.navLiquidGlassFlow.collectAsState()
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.nav_glass), style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(stringResource(com.ilyskyo.blancall.R.string.nav_glass_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 16.dp))
                                }
                                GlassSwitch(
                                    checked = navGlass,
                                    onCheckedChange = { AppPrefs.navLiquidGlassEnabled = it }
                                )
                            }

                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            // ── 触感强度（本 app 自己的四档）──
                            // 不去镜像系统的全局触感开关：直振本来就是为绕开「定制 ROM 把触感
                            // 弱化到无感」而写的（见 ui/common/Haptics.kt），镜像开关等于把那个
                            // 老问题重新请回来。想关，就用这里的「关」。
                            val hapticLevel by AppPrefs.hapticLevelFlow.collectAsState()
                            var showHapticMenu by remember { mutableStateOf(false) }
                            // 存进偏好的是字符串档名；认不出来时按「标准」显示，不给空标签
                            val hapticLabelRes = hapticLevelChoices
                                .firstOrNull { it.first == hapticLevel }?.second
                                ?: hapticLevelChoices[1].second
                            Box {
                                Surface(
                                    onClick = { showHapticMenu = true },
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(com.ilyskyo.blancall.R.string.haptic_strength), style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurface)
                                            Spacer(Modifier.height(2.dp))
                                            Text(stringResource(com.ilyskyo.blancall.R.string.haptic_strength_desc),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(end = 16.dp))
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(stringResource(hapticLabelRes),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                                GlassDropdownMenu(
                                    expanded = showHapticMenu,
                                    onDismissRequest = { showHapticMenu = false }
                                ) {
                                    hapticLevelChoices.forEach { (value, labelId) ->
                                        val picked = hapticLevel == value
                                        GlassMenuItem(
                                            onClick = {
                                                showHapticMenu = false
                                                AppPrefs.setHapticLevel(value)
                                            },
                                            label = {
                                                Text(stringResource(labelId),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface)
                                            },
                                            trailing = {
                                                if (picked) AppIcon(
                                                    kind = AppIconKind.Check,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            // ── 首页副标题（点击编辑；首页品牌栏收起时也能从这里修改）──
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .pressClick { showSubtitleDialog = true }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.home_subtitle), style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(stringResource(com.ilyskyo.blancall.R.string.home_subtitle_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 16.dp))
                                }
                                Text(stringResource(com.ilyskyo.blancall.R.string.edit), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary)
                            }

                            // 内置素材库已移至下方「拓展功能」分组
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.THEME_COLOR)) {
                    // ── 主题色 ──
                    SettingsSectionTitle(R.string.theme_color, visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        val appearance by AppearanceStore.state.collectAsState()
                        val isDark = isBlancallDark()
                        var showCustomPicker by remember { mutableStateOf(false) }
                        val accentIndex = appearance.accentIndex
                        // 6 颗 40dp + 5×8dp = 280dp。可用宽度 = 屏宽 − 页面 40 − 卡片 32 = 288dp（360dp 机型），
                        // 留 8dp 余量。旧版 44dp + 12dp = 324dp 在 360dp 屏溢出 36dp，居中排列 ⇒ 首尾各被裁 18dp。
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 根据系统深色模式选择 primaryDark/primaryLight，保证深色下对比度
                            AccentPresets.forEachIndexed { index, preset ->
                                val isSelected = !appearance.useCustomAccent && index == accentIndex
                                val accentColor = if (isDark) preset.primaryDark else preset.primaryLight
                                Surface(
                                    onClick = { AppearanceStore.setAccentIndex(index) },
                                    shape = RoundedCornerShape(50),
                                    color = if (isSelected) accentColor.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.size(40.dp),
                                    border = if (isSelected)
                                        BorderStroke(2.5.dp, accentColor)
                                    else
                                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(22.dp),
                                            shape = RoundedCornerShape(50),
                                            color = accentColor,
                                            content = {}
                                        )
                                        if (isSelected) {
                                            AppIcon(
                                                kind = AppIconKind.Check,
                                                tint = accentColor,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                        // ── 自定义主题色（色环自由取色）──
                        Surface(
                            onClick = { showCustomPicker = true },
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.theme_color_custom),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(stringResource(com.ilyskyo.blancall.R.string.theme_color_custom_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 16.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val dot = if (appearance.useCustomAccent) Color(appearance.customArgb)
                                    else MaterialTheme.colorScheme.outlineVariant
                                    Box(
                                        Modifier
                                            .size(20.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(dot)
                                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                                    )
                                    if (appearance.useCustomAccent) {
                                        Spacer(Modifier.width(8.dp))
                                        AppIcon(
                                            kind = AppIconKind.Check,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // ── 跟随系统取色（Android 12+ 动态取色）──
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.material_you),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(stringResource(com.ilyskyo.blancall.R.string.material_you_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 16.dp))
                                }
                                GlassSwitch(
                                    checked = appearance.materialYou,
                                    onCheckedChange = { v -> AppearanceStore.update { it.copy(materialYou = v) } }
                                )
                            }
                        }

                        if (showCustomPicker) {
                            // 单独抽一层：GlassModalBottomSheet 的签名里带 SheetState（实验性 M3 API），
                            // 调用点必须 OptIn —— 把 OptIn 关在这个小组件里，别污染整个设置页。
                            CustomAccentSheet(
                                appearance = appearance,
                                onDismiss = { showCustomPicker = false }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.FEATURES)) {
                    // ── 特性 ──
                    SettingsSectionTitle(R.string.features, visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        // 段落首行缩进开关（导入时给未缩进段落补两格；关闭后不再新增缩进）
                        val autoIndentEnabled by AppPrefs.autoIndentEnabledFlow.collectAsState()
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.indent_first_line), style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Text(stringResource(com.ilyskyo.blancall.R.string.indent_first_line_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 16.dp))
                            }
                            GlassSwitch(
                                checked = autoIndentEnabled,
                                onCheckedChange = { AppPrefs.autoIndentEnabled = it }
                            )
                        }

                        HorizontalDivider(
                            Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        // 错题墨迹保留（错题回顾）：学习统计的练习历史中回看答错空的手写笔迹
                        val keepInk by AppPrefs.keepInkEnabledFlow.collectAsState()
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.keep_wrong_ink), style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Text(stringResource(com.ilyskyo.blancall.R.string.keep_wrong_ink_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 16.dp))
                            }
                            GlassSwitch(
                                checked = keepInk,
                                onCheckedChange = { AppPrefs.keepInkEnabled = it }
                            )
                        }

                        HorizontalDivider(
                            Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        // 清空已存墨迹（开关只拦新增，已存数据需手动清）
                        val inkContext = LocalContext.current
                        val inkResources = LocalResources.current
                        val inkScope = rememberCoroutineScope()
                        var confirmClearInk by remember { mutableStateOf(false) }
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(com.ilyskyo.blancall.R.string.clear_saved_ink), style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f))
                            TextButton(onClick = { confirmClearInk = true }) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.clear))
                            }
                        }
                        if (confirmClearInk) {
                            // 墨迹是用户手写的内容、删了重建不了，必须二次确认：
                            // 这一行紧挨「保留错题墨迹」开关，误触概率不低，而旧实现单击即删。
                            DeleteConfirmDialog(
                                title = stringResource(com.ilyskyo.blancall.R.string.clear_ink_confirm_title),
                                message = stringResource(com.ilyskyo.blancall.R.string.clear_ink_confirm_msg),
                                onConfirm = {
                                    confirmClearInk = false
                                    inkScope.launch {
                                        withContext(Dispatchers.IO) {
                                            InkStore.getInstance(
                                                inkContext.filesDir.resolve("ink").absolutePath
                                            ).clearAll()
                                        }
                                        Toast.makeText(
                                            inkContext,
                                            inkResources.getString(com.ilyskyo.blancall.R.string.ink_cleared_toast),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onDismiss = { confirmClearInk = false },
                            )
                        }

                        HorizontalDivider(
                            Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        // ── 句子卡片：点按翻页动画 ──
                        // 只影响「点按评级按钮换卡」那一段飞出；手动上下滑是翻卡手势本体，不能关。
                        val tapExitEnabled by AppPrefs.sentenceTapExitEnabledFlow.collectAsState()
                        val tapExitSpeed by AppPrefs.sentenceTapExitSpeedFlow.collectAsState()
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.sentence_card_anim_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Text(stringResource(com.ilyskyo.blancall.R.string.sentence_card_anim_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 16.dp))
                            }
                            GlassSwitch(
                                checked = tapExitEnabled,
                                onCheckedChange = { AppPrefs.sentenceTapExitEnabled = it }
                            )
                        }
                        AnimatedVisibility(
                            visible = tapExitEnabled,
                            enter = fadeIn(MotionFade.alpha(MotionFade.enter)) +
                                expandVertically(Motion.contentSize()),
                            exit = fadeOut(MotionFade.alpha(MotionFade.exit)) +
                                shrinkVertically(Motion.contentSize())
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp).fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.sentence_card_anim_speed),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        stringResource(
                                            com.ilyskyo.blancall.R.string.sentence_card_anim_speed_value,
                                            (Motion.cardTapExitSeconds(tapExitSpeed) * 1000).roundToInt()
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = tapExitSpeed,
                                    // 拖动只改内存（每帧落盘会在 AtomicFiles 的 fsync 上卡 UI），松手再落盘
                                    onValueChange = { AppPrefs.previewSentenceTapExitSpeed(it) },
                                    onValueChangeFinished = { AppPrefs.flushSentenceTapExitSpeed() },
                                    valueRange = 0f..1f,
                                    steps = 9,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                // 预览卡：同一份 Motion 谱子 + 同一段位移算式，拖动每跨一格就飞一次
                                SentenceTapExitPreview(
                                    enabled = true,
                                    speed = tapExitSpeed,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp)
                                )
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.sentence_card_anim_preview_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.AI)) {
                    // ── AI（独立分组：母项开关 + 子项设置，层级一目了然） ──
                    SettingsSectionTitle("AI", visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        // AI 开关（关闭后所有 AI 入口隐藏）
                        val aiEnabled by AppPrefs.aiEnabledFlow.collectAsState()
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.ai_enable), style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                            }
                            GlassSwitch(
                                checked = aiEnabled,
                                onCheckedChange = { AppPrefs.aiEnabled = it }
                            )
                        }

                        // AI 配置管理（仅开启时显示）：多配置 + 开关式选择
                        // 展开走词表：尺寸=弹簧、alpha=tween，减动效时才会整体坍缩成 snap
                        AnimatedVisibility(
                            visible = aiEnabled,
                            enter = fadeIn(MotionFade.alpha(MotionFade.enter)) +
                                expandVertically(Motion.contentSize()),
                            exit = fadeOut(MotionFade.alpha(MotionFade.exit)) +
                                shrinkVertically(Motion.contentSize())
                        ) {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                HorizontalDivider(
                                    Modifier.padding(bottom = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                )

                                // 子项统一收纳进嵌套玻璃面板（backdrop=false 避免双重模糊）：
                                // 半透明染色 + 1dp 细描边延续全 App 的玻璃语言，与「启用 AI 功能」母项形成从属层次
                                val isDark = isBlancallDark()
                                GlassCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = SmoothRoundedCornerShape(12.dp),
                                    containerColor = if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh
                                    else MaterialTheme.colorScheme.surface,
                                    containerAlpha = if (isDark) 0.90f else 0.85f,
                                    backdrop = false
                                ) {
                                    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                                        Text(stringResource(com.ilyskyo.blancall.R.string.ai_settings), style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(top = 6.dp))

                                        // ── 使用AI挖空（关闭后挖空走本地算法，采集页只采策略与段落）──
                                        val useAiCloze by AppPrefs.useAiClozeFlow.collectAsState()
                                        Row(
                                            Modifier.padding(vertical = 8.dp).fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(stringResource(com.ilyskyo.blancall.R.string.ai_cloze), style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurface)
                                            GlassSwitch(
                                                checked = useAiCloze,
                                                onCheckedChange = { AppPrefs.useAiCloze = it }
                                            )
                                        }

                                        // ── AI 训练分析（与挖空来源解耦：本地挖空也能分析）──
                                        val aiAnalysisEnabled by AppPrefs.aiAnalysisEnabledFlow.collectAsState()
                                        Row(
                                            Modifier.padding(vertical = 8.dp).fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    stringResource(com.ilyskyo.blancall.R.string.ai_analysis),
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    stringResource(com.ilyskyo.blancall.R.string.ai_analysis_desc),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(end = 16.dp)
                                                )
                                            }
                                            GlassSwitch(
                                                checked = aiAnalysisEnabled,
                                                onCheckedChange = { AppPrefs.aiAnalysisEnabled = it }
                                            )
                                        }

                                        // ── AI 等价复核（Pro 旁路，默认关；只影响分析输入，不改判分）──
                                        val aiEquivalenceReview by AppPrefs.aiEquivalenceReviewFlow.collectAsState()
                                        Row(
                                            Modifier.padding(vertical = 8.dp).fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    stringResource(com.ilyskyo.blancall.R.string.ai_equivalence_review),
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    stringResource(com.ilyskyo.blancall.R.string.ai_equivalence_review_desc),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            GlassSwitch(
                                                checked = aiEquivalenceReview,
                                                onCheckedChange = { AppPrefs.aiEquivalenceReview = it }
                                            )
                                        }

                                        // 当前生效配置（供下方统一的「AI 配置」入口显示摘要）
                                        val chatProfiles by AiConfigStore.chatProfilesFlow.collectAsState()
                                        val activeChatId by AiConfigStore.activeChatIdFlow.collectAsState()
                                        val activeChat = chatProfiles.find { it.id == activeChatId }

                                        Spacer(Modifier.height(8.dp))
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                        )
                                        // 保存与 AI 的对话开关（开启后在「我的文章」页显示历史入口）
                                        val aiHistoryEnabled by AppPrefs.aiHistoryEnabledFlow.collectAsState()
                                        Row(
                                            Modifier.padding(vertical = 8.dp).fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(stringResource(com.ilyskyo.blancall.R.string.ai_save_chats), style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurface)
                                                Text(stringResource(com.ilyskyo.blancall.R.string.ai_save_chats_desc),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(end = 16.dp))
                                            }
                                            GlassSwitch(
                                                checked = aiHistoryEnabled,
                                                onCheckedChange = { AppPrefs.aiHistoryEnabled = it }
                                            )
                                        }
                                        Spacer(Modifier.height(12.dp))
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                        )
                                        // 联网搜索开关（开启后提问自动联网搜索核验）
                                        val aiSearchEnabled by AppPrefs.aiSearchEnabledFlow.collectAsState()
                                        Row(
                                            Modifier.padding(vertical = 8.dp).fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(stringResource(com.ilyskyo.blancall.R.string.ai_web_search), style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurface)
                                                Text(stringResource(com.ilyskyo.blancall.R.string.ai_web_search_desc),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            GlassSwitch(
                                                checked = aiSearchEnabled,
                                                onCheckedChange = { AppPrefs.aiSearchEnabled = it }
                                            )
                                        }

                                        Spacer(Modifier.height(8.dp))
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                        )
                                        // ── AI 配置：对话与搜索的唯一入口 ──
                                        // 两套配置本来就同属一页，设置里再分两个入口，用户要记住
                                        // 「改模型去哪儿、改搜索去哪儿」——合并后只有一个「AI 配置」。
                                        val searchProfiles by AiConfigStore.searchProfilesFlow.collectAsState()
                                        val activeSearchId by AiConfigStore.activeSearchIdFlow.collectAsState()
                                        val activeSearch = searchProfiles.find { it.id == activeSearchId }
                                        val configSummary = listOfNotNull(
                                            activeChat?.name?.takeIf { it.isNotBlank() },
                                            activeSearch?.name?.takeIf { it.isNotBlank() }
                                        ).joinToString(" · ")
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .pressClick { navController.navigateOnce("ai_config") }
                                                .padding(vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    stringResource(com.ilyskyo.blancall.R.string.ai_config_title),
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    configSummary.ifBlank {
                                                        stringResource(com.ilyskyo.blancall.R.string.not_selected_yet)
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (configSummary.isNotBlank()) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                stringResource(com.ilyskyo.blancall.R.string.manage_arrow),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.REVIEW)) {
                    // ── 复习 ──
                    SettingsSectionTitle(R.string.memory_plan, visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        val templateId by AppPrefs.reviewTemplateFlow.collectAsState()
                        val templates = listOf(ReviewTemplate.SPRINT, ReviewTemplate.STANDARD, ReviewTemplate.DEEP)
                        Column(Modifier.padding(4.dp)) {
                            templates.forEachIndexed { idx, template ->
                                val isSelected = template.id == templateId
                                OptionRow(
                                    // B2-1/S3：计划名按 id 取资源（name 字段已从算法层移除）
                                    label = when (template.id) {
                                        "sprint" -> stringResource(com.ilyskyo.blancall.R.string.plan_name_sprint)
                                        "deep" -> stringResource(com.ilyskyo.blancall.R.string.plan_name_deep)
                                        else -> stringResource(com.ilyskyo.blancall.R.string.plan_name_standard)
                                    },
                                    description = when (template.id) {
                                        "sprint" -> stringResource(com.ilyskyo.blancall.R.string.plan_aggressive)
                                        "deep" -> stringResource(com.ilyskyo.blancall.R.string.plan_relaxed)
                                        else -> stringResource(com.ilyskyo.blancall.R.string.plan_balanced)
                                    },
                                    selected = isSelected,
                                    onClick = { AppPrefs.reviewTemplateId = template.id }
                                )
                                if (idx < templates.size - 1) {
                                    OptionDivider(
                                        faded = isSelected || templates[idx + 1].id == templateId
                                    )
                                }
                            }
                            // 「每天学多久」是首页今日计划的输入，不属于提醒；
                            // 放在这里而不是提醒卡片的折叠区，关掉提醒后设置仍然可见。
                            HorizontalDivider(
                                Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )
                            StudyDurationSettings()
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.REMINDER)) {
                    // ── 学习提醒 ──
                    SettingsSectionTitle(R.string.study_reminder, visible = sectionTitlesVisible)

                    ReminderSettingsCard()

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.HELP)) {
                    // ── 帮助 ──
                    SettingsSectionTitle(R.string.help_section, visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        Surface(
                            onClick = { navController.navigateOnce("guide") },
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(
                                        AppIconKind.School,
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(stringResource(com.ilyskyo.blancall.R.string.guided_tour), style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                }
                                AppIcon(
                                    AppIconKind.ChevronRight,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(
                            Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                        Surface(
                            // 一次性引导看过后就再也不会弹了，必须有出口能重来 ——
                            // 否则用户误关一次，等于永久失去「长按可以做什么」这条信息
                            onClick = { AppPrefs.resetCoachMarks() },
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(
                                        kind = AppIconKind.Refresh,
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            stringResource(com.ilyskyo.blancall.R.string.coach_reset),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            stringResource(com.ilyskyo.blancall.R.string.coach_reset_desc),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(
                            Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                        Surface(
                            onClick = { navController.navigateOnce("help") },
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(
                                        AppIconKind.Library,
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(stringResource(com.ilyskyo.blancall.R.string.help_about), style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                }
                                AppIcon(
                                    AppIconKind.ChevronRight,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.CONTENT)) {
                    // ── 内容管理 ──
                    SettingsSectionTitle(R.string.content_management, visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        Surface(
                            onClick = { navController.navigateOnce("tag_manager") },
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(
                                        kind = AppIconKind.Tag,
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(stringResource(com.ilyskyo.blancall.R.string.article_tags), style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface)
                                        Text(stringResource(com.ilyskyo.blancall.R.string.article_tags_desc),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                AppIcon(
                                    AppIconKind.ChevronRight,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.DATA)) {
                    // ── 数据（学习数据整机备份，换机/重装可一键迁移） ──
                    SettingsSectionTitle(R.string.data_section, visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.padding(4.dp)) {
                            // 体积可见性：只报数 + 超预算时给一句提示，不做任何删除动作。
                            // 没有记录文件时整行连同分隔线一起不出现 —— 显示「当前 0 B」会被读成
                            // 「有记录但很小」，而事实是「还没有记录」。
                            recordsSizeBytes?.let { size ->
                                Row(
                                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(stringResource(com.ilyskyo.blancall.R.string.data_records_size_title),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface)
                                        Text(
                                            stringResource(com.ilyskyo.blancall.R.string.data_records_size_value,
                                                formatFileSize(size)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(end = 16.dp)
                                        )
                                        if (size >= RECORDS_SIZE_BUDGET_BYTES) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(stringResource(com.ilyskyo.blancall.R.string.data_records_size_warn),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.padding(end = 16.dp))
                                        }
                                    }
                                    // 归档出口（审计 2.2-15）：只在记录多到能归档时才做动作；
                                    // 数量不足时按钮仍在（教用户有这个能力），点击给一句「暂无需归档」
                                    TextButton(onClick = {
                                        backupScope.launch {
                                            val total = withContext(Dispatchers.IO) {
                                                archiveRecordRepo.awaitLoaded()
                                                archiveRecordRepo.records.value.size
                                            }
                                            archiveCandidateCount =
                                                (total - RecordRepository.ARCHIVE_KEEP_RECENT).coerceAtLeast(0)
                                            if (archiveCandidateCount <= 0) {
                                                Toast.makeText(
                                                    backupContext,
                                                    backupResources.getString(com.ilyskyo.blancall.R.string.data_archive_none),
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            } else {
                                                archiveDialogVisible = true
                                            }
                                        }
                                    }) {
                                        Text(stringResource(com.ilyskyo.blancall.R.string.data_archive_action))
                                    }
                                }

                                HorizontalDivider(
                                    Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                )
                            }

                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.export_backup), style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(stringResource(com.ilyskyo.blancall.R.string.export_backup_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 16.dp))
                                }
                                TextButton(onClick = {
                                    // 先选类别，再选文件：见页面顶部的 BackupPickerSheet
                                    backupPickerVisible = true
                                }) { Text(stringResource(com.ilyskyo.blancall.R.string.export_action)) }
                            }

                            HorizontalDivider(
                                Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )

                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.import_backup), style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(stringResource(com.ilyskyo.blancall.R.string.import_backup_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 16.dp))
                                }
                                TextButton(onClick = {
                                    // 放开 MIME 过滤：部分文件管理器返回的备份类型不固定，
                                    // 内容合法性由导入时的备份清单校验兜底
                                    backupImportLauncher.launch(arrayOf("*/*"))
                                }) { Text(stringResource(com.ilyskyo.blancall.R.string.import_action)) }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.EXTENSIONS)) {
                    // ── 拓展功能 ──
                    SettingsSectionTitle(R.string.extensions, visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        // ── 内置素材库：多库各自可启用，未来可继续追加 ──
                        Text(stringResource(com.ilyskyo.blancall.R.string.built_in_library), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                        val enabledSet by AppPrefs.builtInLibraryKeysFlow.collectAsState()
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.western_thoughts), style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                            }
                            GlassSwitch(
                                checked = "western" in enabledSet,
                                onCheckedChange = { AppPrefs.setLibraryEnabled("western", it) }
                            )
                        }
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.library_gaokao), style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                            }
                            GlassSwitch(
                                checked = "gaokao" in enabledSet,
                                onCheckedChange = { AppPrefs.setLibraryEnabled("gaokao", it) }
                            )
                        }
                        // 预留更多库：在此 Row 之后追加即可（如化学句子大全）

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 内容包：用户自己的 zip（txt/md + 清单），可浏览、可一键全文导入
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.content_pack_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.content_pack_settings_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 16.dp)
                                )
                            }
                            GlassButton(
                                onClick = { navController.navigateOnce("content_packs") },
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.import_action),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        // 数据互换：人类可读 JSON 导出 + CSV 回灌
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.interchange_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.interchange_settings_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 16.dp)
                                )
                            }
                            GlassButton(
                                onClick = { navController.navigateOnce("data_interchange") },
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.open),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.ABOUT)) {
                    // ── 关于 ──
                    SettingsSectionTitle(R.string.about_section, visible = sectionTitlesVisible)

                    GlassCard(
                        backdrop = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = SmoothRoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Blancall", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(2.dp))
                            Text("Fill the blank, recall the knowledge.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(6.dp))
                            Text(stringResource(com.ilyskyo.blancall.R.string.app_tagline),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            Text(stringResource(com.ilyskyo.blancall.R.string.app_features_line),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                if (showSection(SettingsGroup.DONATION)) {
                    // ── 赞赏区 ──
                    // 整块可被「隐藏该区域」收起。隐藏态是**会话级**的（SettingsSessionState，
                    // 只在内存里，不落盘）：本次使用不再出现，软件重新启动后自动恢复。
                    if (!SettingsSessionState.donationHidden) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            // 二级页里标题栏已经写着「支持 Blancall」，这一行只留右侧动作按钮；
                            // 单子项时 SpaceBetween 会把按钮推到左边，所以按是否显示标题切排列
                            horizontalArrangement = if (sectionTitlesVisible) Arrangement.SpaceBetween
                            else Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (sectionTitlesVisible) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.donation_heading), style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                            // 圆圈按钮：右边缘与下方卡片的右边框对齐，提示这一行可以点
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                            CircleShape
                                        )
                                        .pressClick(tier = PressTier.Icon) { showDonationMenu = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppIcon(
                                        kind = AppIconKind.MoreVert,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                        contentDescription = stringResource(com.ilyskyo.blancall.R.string.more)
                                    )
                                }
                                GlassDropdownMenu(
                                    expanded = showDonationMenu,
                                    onDismissRequest = { showDonationMenu = false }
                                ) {
                                    GlassMenuItem(
                                        onClick = {
                                            showDonationMenu = false
                                            SettingsSessionState.donationHidden = true
                                            // 二级页里藏掉的正是这一页的全部内容：留在原地会看到一片空白
                                            activeGroupId = null
                                        },
                                        label = {
                                            Column {
                                                Text(stringResource(com.ilyskyo.blancall.R.string.donation_hide),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface)
                                                Spacer(Modifier.height(2.dp))
                                                Text(stringResource(com.ilyskyo.blancall.R.string.donation_hide_hint),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    )
                                    GlassMenuItem(
                                        onClick = {
                                            showDonationMenu = false
                                            startSaveDonationQr()
                                        },
                                        label = {
                                            Text(stringResource(com.ilyskyo.blancall.R.string.donation_save_qr),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface)
                                        }
                                    )
                                }
                            }
                        }

                        GlassCard(
                            backdrop = false,
                            modifier = Modifier.fillMaxWidth(),
                            shape = SmoothRoundedCornerShape(14.dp)
                        ) {
                            val qrSide = if (LocalIsLargeScreen) 200.dp else 168.dp
                            Column(
                                modifier = Modifier.padding(20.dp).fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.donation_statement),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center)
                                Spacer(Modifier.height(6.dp))
                                Text(stringResource(com.ilyskyo.blancall.R.string.donation_invite),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                    textAlign = TextAlign.Center)
                                Spacer(Modifier.height(16.dp))
                                // 二维码必须「白底黑码」才能被相机识别：这里的 Color.White 是刚性要求，
                                // 不要换成 colorScheme.surface 或半透明白，深色模式下会掉对比度导致扫不出。
                                // clip 必须写在 background 之前，否则圆角不生效（background(shape) 只画底、不裁内容）。
                                Box(
                                    modifier = Modifier
                                        .size(qrSide)
                                        .clip(SmoothRoundedCornerShape(14.dp))
                                        .background(Color.White)
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.appreciation_qr_card),
                                        contentDescription = stringResource(com.ilyskyo.blancall.R.string.donation_qr),
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Fit
                                    )
                                }
                            }
                        }
                    }

                    // ── 赞赏码保存完成弹窗 ──
                    AnimatedOverlayPresence(target = donationSavedDir) { dir ->
                        BlancallAlertDialog(
                            onDismissRequest = { donationSavedDir = null },
                            title = {
                                Text(stringResource(com.ilyskyo.blancall.R.string.donation_saved_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface)
                            },
                            text = {
                                Text(stringResource(com.ilyskyo.blancall.R.string.donation_saved_body, dir),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    donationSavedDir = null
                                    launchWeChat(donationContext)
                                }) { Text(stringResource(com.ilyskyo.blancall.R.string.donation_open_wechat)) }
                            },
                            dismissButton = {
                                TextButton(onClick = { donationSavedDir = null }) {
                                    Text(stringResource(com.ilyskyo.blancall.R.string.done))
                                }
                            }
                        )
                    }
                }

                if (showSection(SettingsGroup.ABOUT)) {
                    // ── 版本号 ──
                    val context = LocalContext.current
                    val versionName = remember {
                        runCatching {
                            @Suppress("DEPRECATION")
                            context.packageManager.getPackageInfo(context.packageName, 0).versionName
                        }.getOrNull() ?: ""
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(
                        "Blancall v$versionName",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    // ── 首页副标题编辑弹窗 ──
    AnimatedOverlayPresence(visible = showSubtitleDialog) {
        var editText by remember(homeSubtitle) { mutableStateOf(homeSubtitle) }
        BlancallAlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.edit_home_subtitle)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = editText,
                        // 默认副标题 38 字 > 旧 30 字限制，编辑会被拦截；取消限制
                        onValueChange = { editText = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(com.ilyskyo.blancall.R.string.custom_subtitle)) },
                        shape = SmoothRoundedCornerShape(12.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        // 直接保存（允许清空：清空即移除副标题）
                        AppPrefs.subtitle = editText
                        showSubtitleDialog = false
                    },
                    shape = SmoothRoundedCornerShape(14.dp)
                ) { Text(stringResource(com.ilyskyo.blancall.R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showSubtitleDialog = false }) {
                    Text(stringResource(com.ilyskyo.blancall.R.string.cancel))
                }
            }
        )
    }

    // ── 归档确认弹窗：确认后才导出并裁剪 ──
    AnimatedOverlayPresence(visible = archiveDialogVisible) {
        BlancallAlertDialog(
            onDismissRequest = { archiveDialogVisible = false },
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.data_archive_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        com.ilyskyo.blancall.R.string.data_archive_confirm_body,
                        archiveCandidateCount, RecordRepository.ARCHIVE_KEEP_RECENT
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        archiveDialogVisible = false
                        backupScope.launch {
                            val olds = withContext(Dispatchers.IO) {
                                archiveRecordRepo.oldestRecords(archiveCandidateCount)
                            }
                            if (olds.isEmpty()) return@launch
                            pendingArchive = olds
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                            recordsArchiveLauncher.launch("blancall_records_archive_$stamp.json")
                        }
                    },
                    shape = SmoothRoundedCornerShape(14.dp)
                ) { Text(stringResource(com.ilyskyo.blancall.R.string.data_archive_action)) }
            },
            dismissButton = {
                TextButton(onClick = { archiveDialogVisible = false }) {
                    Text(stringResource(com.ilyskyo.blancall.R.string.cancel))
                }
            }
        )
    }

    // ── 导入备份确认弹窗：确认后才覆盖当前学习数据 ──
    AnimatedOverlayPresence(target = pendingImportUri) { importUri ->
        BlancallAlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.import_backup_title)) },
            text = {
                Text(stringResource(com.ilyskyo.blancall.R.string.import_backup_warning))
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingImportUri = null
                        // 导入是破坏性整库替换 + 全量重载：不能被「离开设置页/旋转屏幕」取消，
                        // 否则文件已换、内存未重载，下一次任意保存会把恢复的数据覆盖回旧库。
                        // NonCancellable 让这次 job 不受 rememberCoroutineScope 生命周期影响。
                        backupScope.launch(NonCancellable) {
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    // 先落到缓存临时包：ZipFile 需随机读取，且避免边读 SAF 边写盘。
                                    // 复制阶段就按上限截断：选择器是 */*，先无上限复制再校验等于
                                    // 允许任意大文件写满 cache；失败路径必须删除临时包。
                                    val temp = File(backupContext.cacheDir, "backup_import.zip")
                                    try {
                                        backupContext.contentResolver.openInputStream(importUri)?.use { input ->
                                            temp.outputStream().use { output ->
                                                val buffer = ByteArray(8192)
                                                var total = 0L
                                                while (true) {
                                                    val read = input.read(buffer)
                                                    if (read < 0) break
                                                    total += read
                                                    if (total > BackupManager.MAX_TOTAL_BYTES) {
                                                        throw BackupManager.BackupError.TooLarge(null)
                                                    }
                                                    output.write(buffer, 0, read)
                                                }
                                            }
                                        } ?: throw BackupManager.BackupError.CannotRead()
                                        BackupManager.restoreZip(temp, backupContext.filesDir)
                                    } finally {
                                        temp.delete()
                                    }
                                }
                            }
                            result.onSuccess {
                                recordsVersion++   // 文件被整体替换 → 让体积那一行重算
                                // 全量重载各 Store 的内存镜像（B1-3）：漏一个就会在下次写盘时
                                // 用旧内存覆盖刚恢复的数据 —— 清单完整性由 LearningDataReloaderTest 钉死
                                val reloadFailures = withContext(Dispatchers.IO) {
                                    LearningDataReloader.reloadAll(backupContext)
                                }
                                val doneText = when {
                                    it.removed > 0 -> backupResources.getString(
                                        R.string.backup_restore_done_cleaned, it.restored, it.removed
                                    )
                                    // 部分类目备份：说清楚是「几类」而不是「整库」
                                    it.groups > 0 -> backupResources.getQuantityString(
                                        R.plurals.backup_restore_groups,
                                        it.restored,
                                        it.restored,
                                        it.groups,
                                    )
                                    else -> backupResources.getString(R.string.backup_restore_done, it.restored)
                                }
                                backupRestartMessage = doneText +
                                    backupResources.getString(R.string.backup_restore_applied_hint) +
                                    if (reloadFailures > 0) {
                                        // 个别 Store 重载失败：数据已在盘上、重启后必然生效 —— 如实说明
                                        backupResources.getString(
                                            R.string.backup_restore_reload_failed, reloadFailures
                                        )
                                    } else ""
                            }.onFailure {
                                Toast.makeText(
                                    backupContext,
                                    backupResources.getString(
                                        R.string.backup_import_failed,
                                        backupErrorMessage(backupContext, it)
                                    ),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    shape = SmoothRoundedCornerShape(14.dp)
                ) { Text(stringResource(com.ilyskyo.blancall.R.string.import_action)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportUri = null }) { Text(stringResource(com.ilyskyo.blancall.R.string.cancel)) }
            }
        )
    }

    // ── 导入成功提示：各 Store 已全量重载（B1-3），无需重启 ──
    AnimatedOverlayPresence(target = backupRestartMessage) { message ->
        BlancallAlertDialog(
            onDismissRequest = { backupRestartMessage = null },
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.import_success)) },
            text = { Text(message) },
            confirmButton = {
                Button(
                    onClick = { backupRestartMessage = null },
                    shape = SmoothRoundedCornerShape(14.dp)
                ) { Text(stringResource(com.ilyskyo.blancall.R.string.done)) }
            }
        )
    }
    }
}

/**
 * 练习记录体积预算：超过就在设置页给一句「建议导出备份」。
 *
 * 为什么是 20 MB：`records.json` 是全量常驻内存的 JSONL，审计估 1 万条约 15–25 MB，
 * 到那个量级时冷启动解析已经开始可感。这里只在用户看得见的地方点出来 ——
 * **不做静默淘汰**：删掉的是用户自己练出来的履历，只能由用户自己决定。
 */
private const val RECORDS_SIZE_BUDGET_BYTES = 20L * 1024 * 1024

/**
 * 文件大小的人类可读写法（B/KB/MB/GB，一位小数）。
 * 用 [Locale.US] 固定小数点，避免在逗号做小数分隔符的语言里出现「1,5 MB」这种和别处不一致的写法。
 */
private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes.toDouble() / (1L shl 30))
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1L shl 20))
    bytes >= 1L shl 10 -> String.format(Locale.US, "%.1f KB", bytes.toDouble() / (1L shl 10))
    else -> "$bytes B"
}

/**
 * 备份错误 → 本地化展示文案。
 *
 * Toast 在协程里弹（`backupScope.launch`），取不到 @Composable 上下文，所以用
 * `Context.getString` 而不是 `stringResource`；数据层只给错误类型
 * （[BackupManager.BackupError]），文案归属这条线不断（键 `backup_err_*`）。
 */
private fun backupErrorMessage(context: Context, e: Throwable): String = when (e) {
    is BackupManager.BackupError.NotABackup -> context.getString(R.string.backup_err_not_backup)
    is BackupManager.BackupError.CorruptManifest -> context.getString(R.string.backup_err_corrupt)
    is BackupManager.BackupError.UnsupportedVersion -> context.getString(R.string.backup_err_version)
    is BackupManager.BackupError.Incomplete -> context.getString(R.string.backup_err_incomplete, e.entryName)
    is BackupManager.BackupError.TooLarge -> context.getString(R.string.backup_err_too_large)
    is BackupManager.BackupError.UnsafeEntry -> context.getString(R.string.backup_err_unsafe, e.entryName)
    is BackupManager.BackupError.EmptyData -> context.getString(R.string.backup_err_empty)
    is BackupManager.BackupError.NothingToExport -> context.getString(R.string.backup_err_nothing)
    is BackupManager.BackupError.CannotWrite -> context.getString(R.string.backup_err_cannot_write)
    is BackupManager.BackupError.CannotRead -> context.getString(R.string.backup_err_cannot_read)
    else -> context.getString(R.string.backup_err_unknown)
}

/**
 * 自定义主题色面板：色环取色（复用标签取色器，颜色数学全在 ColorOps 里）。
 *
 * 取色即生效 —— 拖动色环时整页颜色会跟着「溶」过去（BlancallTheme 的 140ms 过渡），
 * 不需要「应用」按钮，所以底部只有一个「完成」用来收起面板。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomAccentSheet(
    appearance: AppearanceSnapshot,
    onDismiss: () -> Unit,
) {
    // 拖动期间只改内存，离开组合这一下才落盘 —— 滑掉面板、点完成、返回键都走这里
    DisposableEffect(Unit) { onDispose { AppearanceStore.flush() } }
    GlassModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(stringResource(com.ilyskyo.blancall.R.string.theme_color_custom),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(12.dp))
            // 色环拖动同样是每帧回调 → 只改内存，面板关闭时统一落盘
            TagColorPicker(
                color = if (appearance.useCustomAccent) appearance.customArgb
                else appearance.accentPreset().primaryLight.toArgb(),
                previewName = "Aa",
                onColorChange = { c ->
                    AppearanceStore.preview {
                        it.copy(customArgb = c or (0xFF shl 24), useCustomAccent = true)
                    }
                }
            )
            Spacer(Modifier.height(16.dp))
            GlassButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(com.ilyskyo.blancall.R.string.done),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/**
 * 触感强度的四个可选项：`value` 存进偏好（与 ui.common.HapticLevel 的字符串一一对应），
 * `label` 上屏。顺序就是屏幕上从左到右 —— 「关」放最后，避免手滑点掉全部反馈。
 */
// 顶层数据表不是组合上下文，所以存 @StringRes，由渲染处解出来（与底栏 tab 同一做法）
private val hapticLevelChoices = listOf(
    "light" to com.ilyskyo.blancall.R.string.haptic_weak,
    "standard" to com.ilyskyo.blancall.R.string.haptic_standard,
    "strong" to com.ilyskyo.blancall.R.string.haptic_strong,
    "off" to com.ilyskyo.blancall.R.string.haptic_off,
)

/**
 * 设置分区标题。
 *
 * 只在「1 级」写标题：完整布局与紧凑布局的顶层，标题把分区串成目录；进了 2 级页之后，
 * 标题栏已经写着同一个分区名，正文里再写一遍等于同一句话说两次。
 * 判定由调用点传 [visible]，组件本身不猜 —— 这条规则将来要改也只改一处，不会散在 13 个分区里。
 */
@Composable
private fun SettingsSectionTitle(titleRes: Int, visible: Boolean) {
    SettingsSectionTitle(stringResource(titleRes), visible)
}

@Composable
private fun SettingsSectionTitle(text: String, visible: Boolean) {
    if (!visible) return
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary
    )
}

/**
 * 单选项行。
 *
 * 选中态不是「整行铺底的矩形」，而是一块**内缩的圆角高亮**：
 * 距卡片左右各 8dp（卡片自身的 4dp 内边距 + 本行的 4dp）、
 * 上下各 6dp（卡片 4dp + 本行 2dp），圆角 10dp。
 * 旧实现直接吃 [Surface] 默认的 RectangleShape，直角块一路顶到卡片描边，
 * 又比分隔线（左右各内缩 16dp）宽出一截，看着像一块贴错位置的色块。
 *
 * 三个容易踩的点：
 * - 行内水平 padding 由 16dp 收到 12dp，正好抵消行级的 4dp 缩进 ——
 *   文字左缘仍与卡片里其它行（界面语言、开关行都是 20dp）严格对齐。
 * - 右侧勾图钉**常驻 20dp 占位**，只用透明度/缩放表达选中：否则勾出现时
 *   会把 weight(1f) 的文字区挤窄，description 的换行点一变、行高就跳。
 * - 未选中底色用 Transparent 而非 surface：GlassCard 的底本来就与 surface 同色，
 *   铺一层不透明色只会在圆角处多出一圈色差。
 * - 文字不随选中换色：内缩色块 + 勾已经说清「这一项是选中的」，
 *   再把标题染成主色会让整行读起来像强调/链接，也会和右侧「当前值用主色」的摘要行撞语义。
 */
@Composable
private fun OptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    description: String? = null
) {
    // 深色底更吃颜色，选中块的浓度要比浅色高一档才看得出边界
    val highlight = MaterialTheme.colorScheme.primary.copy(
        alpha = if (isBlancallDark()) 0.18f else 0.10f
    )
    // 选中块与勾图共用同一条淡入时长：两者是同一个动作（「这一项现在是选中的」），
    // 色块硬切、勾渐显会让它们读起来像两个事件。
    val rowColor by animateColorAsState(
        targetValue = if (selected) highlight else Color.Transparent,
        animationSpec = MotionFade.color(MotionFade.enter),
        label = "optionHighlight"
    )
    val checkPresence by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = MotionFade.alpha(MotionFade.enter),
        label = "optionCheck"
    )
    Surface(
        onClick = onClick,
        color = rowColor,
        shape = SmoothRoundedCornerShape(10.dp),
        modifier = Modifier
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .fillMaxWidth()
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface)
                if (description != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(description,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                AppIcon(
                    kind = AppIconKind.Check,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(20.dp)
                        .alpha(checkPresence)
                        .scale(0.82f + 0.18f * checkPresence)
                )
            }
        }
    }
}

/**
 * 选项之间的细分隔线。[faded] 为真时淡出但保留 1dp 占位（不参与布局变化）。
 *
 * 选中块自己有完整的圆角边界，线压在上头会显得脏；同时它比线宽 8dp，
 * 两者并存时右端会露出「线在块里断掉」的错觉。所以选中项上下相邻的线一律淡出。
 */
@Composable
private fun OptionDivider(faded: Boolean) {
    val lineAlpha by animateFloatAsState(
        targetValue = if (faded) 0f else 0.3f,
        animationSpec = MotionFade.alpha(MotionFade.enter),
        label = "optionDivider"
    )
    HorizontalDivider(
        Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = lineAlpha)
    )
}

// ========== 学习时长 / 学习提醒设置 ==========

/**
 * 每日学习时长（分钟）。
 *
 * 它只喂首页「今日计划」，与通知里的「今天还差几次」（dailyPracticeGoal）是两个目标。
 * 放在复习计划卡片里、且不随提醒开关消失：关掉提醒的人仍然有每日计划要设置。
 */
@Composable
private fun StudyDurationSettings() {
    val goalMinutes by ReminderPrefs.goalMinutesFlow.collectAsState()
    var showCustomMinutesDialog by remember { mutableStateOf(false) }
    var customMinutesInput by remember { mutableStateOf("") }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(stringResource(com.ilyskyo.blancall.R.string.daily_goal), style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        // 当前值可能恰是放不下的那个预设：保它可见，否则整行会像“没选中”
        val durationPresets = listOf(5, 10, 20)
        AdaptiveChipRow(
            modifier = Modifier.fillMaxWidth(),
            spacing = 8.dp,
            alwaysTrailing = 1,
            keepIndices = if (goalMinutes in durationPresets) {
                setOf(durationPresets.indexOf(goalMinutes))
            } else {
                emptySet()
            },
        ) {
            durationPresets.forEach { mins ->
                FilterChip(
                    selected = goalMinutes == mins,
                    onClick = { ReminderPrefs.goalMinutes = mins },
                    label = { AdaptiveChipLabel(stringResource(com.ilyskyo.blancall.R.string.minutes_unit, mins)) },
                    shape = SmoothRoundedCornerShape(8.dp)
                )
            }
            FilterChip(
                selected = goalMinutes !in listOf(5, 10, 20),
                onClick = {
                    customMinutesInput = if (goalMinutes in listOf(5, 10, 20)) "" else goalMinutes.toString()
                    showCustomMinutesDialog = true
                },
                label = {
                    AdaptiveChipLabel(
                        if (goalMinutes in listOf(5, 10, 20)) stringResource(com.ilyskyo.blancall.R.string.custom)
                        else stringResource(com.ilyskyo.blancall.R.string.minutes_unit, goalMinutes)
                    )
                },
                shape = SmoothRoundedCornerShape(8.dp)
            )
        }
    }

    AnimatedOverlayPresence(visible = showCustomMinutesDialog) {
        BlancallAlertDialog(
            onDismissRequest = { showCustomMinutesDialog = false },
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.custom_daily_goal_title)) },
            text = {
                OutlinedTextField(
                    value = customMinutesInput,
                    onValueChange = { input ->
                        customMinutesInput = input.filter { it.isDigit() }.take(4)
                    },
                    label = { Text(stringResource(com.ilyskyo.blancall.R.string.minutes_field_label)) },
                    suffix = { Text(stringResource(com.ilyskyo.blancall.R.string.minutes_word)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            },
            confirmButton = {
                TextButton(
                    enabled = customMinutesInput.toIntOrNull() != null,
                    onClick = {
                        customMinutesInput.toIntOrNull()?.let { ReminderPrefs.goalMinutes = it.coerceIn(1, 1440) }
                        showCustomMinutesDialog = false
                    }
                ) { Text(stringResource(com.ilyskyo.blancall.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomMinutesDialog = false }) {
                    Text(stringResource(com.ilyskyo.blancall.R.string.cancel))
                }
            }
        )
    }
}

private fun openReminderNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(intent) }
}

/** 权限 / 渠道被系统关掉时的提示行：文案 + 一个直接去系统设置的出口。 */
@Composable
private fun ReminderStatusRow(text: String, action: String, onAction: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onErrorContainer
        )
        TextButton(onClick = onAction) {
            Text(action, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun QuietHourRow(labelRes: Int, minutes: Int, onClick: () -> Unit) {
    val context = LocalContext.current
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(labelRes), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface)
            Text(
                NotificationHelper.formatTimeOfDay(context, minutes),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderSettingsCard() {
    val context = LocalContext.current
    val locale = context.resources.configuration.locales[0]
    val enabled by ReminderPrefs.enabledFlow.collectAsState()
    val hour by ReminderPrefs.hourFlow.collectAsState()
    val minute by ReminderPrefs.minuteFlow.collectAsState()
    val frequency by ReminderPrefs.frequencyFlow.collectAsState()
    val reminderDays by ReminderPrefs.reminderDaysFlow.collectAsState()
    val quietEnabled by ReminderPrefs.quietHoursEnabledFlow.collectAsState()
    val quietStart by ReminderPrefs.quietStartMinutesFlow.collectAsState()
    val quietEnd by ReminderPrefs.quietEndMinutesFlow.collectAsState()
    val dailyGoal by ReminderPrefs.dailyPracticeGoalFlow.collectAsState()

    var showTimePicker by remember { mutableStateOf(false) }
    var showQuietStartPicker by remember { mutableStateOf(false) }
    var showQuietEndPicker by remember { mutableStateOf(false) }
    var showCustomGoalDialog by remember { mutableStateOf(false) }
    var customGoalInput by remember { mutableStateOf("") }

    // 系统通知可能在本页之外被改（权限弹窗 / 系统设置 / 通知渠道被关），
    // 每次回到前台重读一次，否则开关会一直显示过期的「已开启」
    var notificationStatus by remember { mutableStateOf(ReminderNotifications.status(context)) }
    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        val owner = lifecycleOwner ?: return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationStatus = ReminderNotifications.status(context)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val nextAt = ReminderSchedule.nextAt(LocalDateTime.now(), hour, minute, reminderDays)
    val nextAtText = NotificationHelper.formatReminderTime(context, nextAt)
    val reminderInQuietHours = quietEnabled &&
        ReminderPlan.isQuietMinute(hour * 60 + minute, quietStart, quietEnd)

    fun reschedule() {
        // WorkManager 未初始化等异常不应崩设置页；下一次回前台还有补调度兜底
        runCatching { ReminderWorker.scheduleNext(context) }
    }

    GlassCard(
        backdrop = false,
        modifier = Modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(4.dp)) {
            // ── 开关行 ──
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(com.ilyskyo.blancall.R.string.reminder_enable), style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        when {
                            !enabled -> stringResource(com.ilyskyo.blancall.R.string.reminder_off_state)
                            !notificationStatus.notificationsEnabled ->
                                stringResource(com.ilyskyo.blancall.R.string.reminder_on_blocked)
                            notificationStatus.channelsBlocked ->
                                stringResource(com.ilyskyo.blancall.R.string.reminder_on_channel_blocked)
                            else -> stringResource(com.ilyskyo.blancall.R.string.reminder_on_at, nextAtText)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (enabled && !notificationStatus.allGood) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                GlassSwitch(
                    checked = enabled,
                    onCheckedChange = { newEnabled ->
                        ReminderPrefs.enabled = newEnabled
                        if (newEnabled) {
                            // 先排期，再请求权限。旧实现只在「权限已授予」的分支里补排，
                            // 权限恰好被拒时队列里连 Worker 都没有 —— 界面显示「已开启 · 下次 20:00」，
                            // 当天却一声不响，用户开完就锁屏根本不会回来触发 onResume 兜底。
                            runCatching { ReminderWorker.scheduleNext(context) }
                            (context as? MainActivity)?.requestNotificationPermissionIfNeeded()
                        } else {
                            runCatching { ReminderWorker.cancel(context) }
                        }
                        notificationStatus = ReminderNotifications.status(context)
                    }
                )
            }

            // ── 展开设置（仅开启时显示）──
            AnimatedVisibility(
                visible = enabled,
                enter = fadeIn(MotionFade.alpha(MotionFade.enter)) +
                    expandVertically(Motion.contentSize()),
                exit = fadeOut(MotionFade.alpha(MotionFade.exit)) +
                    shrinkVertically(Motion.contentSize())
            ) {
                Column {
                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )

                    // 提醒时间
                    Surface(
                        onClick = { showTimePicker = true },
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(com.ilyskyo.blancall.R.string.reminder_time), style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    NotificationHelper.formatTimeOfDay(context, hour * 60 + minute),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("▸", style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    // 提醒时间落在免打扰窗口里时，当天会被 Worker 静默跳过；
                    // 以前没有任何地方告诉用户，现在把因果关系直接写在时间下面
                    if (reminderInQuietHours) {
                        Text(
                            stringResource(com.ilyskyo.blancall.R.string.reminder_time_in_quiet_hours),
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )

                    // 提醒频率与提醒日
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(stringResource(com.ilyskyo.blancall.R.string.reminder_frequency), style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ReminderFrequency.entries.forEach { freq ->
                                FilterChip(
                                    selected = frequency == freq,
                                    onClick = {
                                        ReminderPrefs.frequency = freq
                                        reschedule()
                                    },
                                    label = { Text(stringResource(freq.labelRes), style = MaterialTheme.typography.labelSmall) },
                                    shape = SmoothRoundedCornerShape(8.dp)
                                )
                            }
                        }

                        if (frequency == ReminderFrequency.CUSTOM) {
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(com.ilyskyo.blancall.R.string.reminder_days), style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                DayOfWeek.values().forEach { day ->
                                    val selected = day in reminderDays
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            val newDays = if (selected) reminderDays - day else reminderDays + day
                                            if (newDays.isEmpty()) {
                                                // 空集合会让提醒彻底静默；宁可拦下这次取消
                                                Toast.makeText(
                                                    context,
                                                    com.ilyskyo.blancall.R.string.reminder_keep_one_day,
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            } else {
                                                ReminderPrefs.frequency = ReminderFrequency.CUSTOM
                                                ReminderPrefs.reminderDays = newDays
                                                reschedule()
                                            }
                                        },
                                        label = {
                                            Text(
                                                ReminderSchedule.shortDayName(day, locale),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        },
                                        shape = SmoothRoundedCornerShape(8.dp)
                                    )
                                }
                            }
                        } else if (frequency != ReminderFrequency.DAILY) {
                            // 预设档以前只写「每周 3 天」，用户看不出是哪三天
                            Spacer(Modifier.height(8.dp))
                            Text(
                                ReminderSchedule.formatDays(reminderDays, locale),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )

                    // 每日练习次数目标：通知里的「今天还差 N 次」按它计算。
                    // 与上面的「每日学习时长」是两个目标，分开放在各自语义正确的位置。
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(stringResource(com.ilyskyo.blancall.R.string.custom_goal_label), style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(com.ilyskyo.blancall.R.string.reminder_daily_goal_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(1, 3, 5, 10).forEach { g ->
                                FilterChip(
                                    selected = dailyGoal == g,
                                    onClick = { ReminderPrefs.dailyPracticeGoal = g },
                                    label = {
                                        AdaptiveChipLabel(
                                            stringResource(com.ilyskyo.blancall.R.string.goal_count_chip, g)
                                        )
                                    },
                                    shape = SmoothRoundedCornerShape(8.dp)
                                )
                            }
                            FilterChip(
                                selected = dailyGoal !in listOf(1, 3, 5, 10),
                                onClick = {
                                    customGoalInput = if (dailyGoal in listOf(1, 3, 5, 10)) "" else dailyGoal.toString()
                                    showCustomGoalDialog = true
                                },
                                label = {
                                    AdaptiveChipLabel(
                                        if (dailyGoal in listOf(1, 3, 5, 10)) {
                                            stringResource(com.ilyskyo.blancall.R.string.custom)
                                        } else {
                                            stringResource(com.ilyskyo.blancall.R.string.goal_count_chip, dailyGoal)
                                        }
                                    )
                                },
                                shape = SmoothRoundedCornerShape(8.dp)
                            )
                        }
                    }

                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )

                    // 免打扰时段
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Row(
                            Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(com.ilyskyo.blancall.R.string.reminder_quiet_hours),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    if (quietEnabled) {
                                        "${NotificationHelper.formatTimeOfDay(context, quietStart)} – " +
                                            NotificationHelper.formatTimeOfDay(context, quietEnd)
                                    } else {
                                        stringResource(com.ilyskyo.blancall.R.string.reminder_off_state)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            GlassSwitch(
                                checked = quietEnabled,
                                onCheckedChange = {
                                    ReminderPrefs.quietHoursEnabled = it
                                    reschedule()
                                }
                            )
                        }
                        AnimatedVisibility(
                            visible = quietEnabled,
                            enter = fadeIn(MotionFade.alpha(MotionFade.enter)) +
                                expandVertically(Motion.contentSize()),
                            exit = fadeOut(MotionFade.alpha(MotionFade.exit)) +
                                shrinkVertically(Motion.contentSize())
                        ) {
                            Column {
                                Spacer(Modifier.height(4.dp))
                                QuietHourRow(com.ilyskyo.blancall.R.string.date_range_start, quietStart) {
                                    showQuietStartPicker = true
                                }
                                QuietHourRow(com.ilyskyo.blancall.R.string.date_range_end, quietEnd) {
                                    showQuietEndPicker = true
                                }
                                if (quietStart == quietEnd) {
                                    Text(
                                        stringResource(com.ilyskyo.blancall.R.string.reminder_quiet_same),
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )

                    // 系统通知状态：权限被拒 / 渠道被关时给出明确出口，
                    // 不再让开关在「系统已拦截」的情况下继续显示「已开启」
                    if (!notificationStatus.notificationsEnabled) {
                        ReminderStatusRow(
                            text = stringResource(com.ilyskyo.blancall.R.string.reminder_notifications_off),
                            action = stringResource(com.ilyskyo.blancall.R.string.reminder_open_settings),
                            onAction = { openReminderNotificationSettings(context) }
                        )
                    } else if (notificationStatus.channelsBlocked) {
                        ReminderStatusRow(
                            text = stringResource(com.ilyskyo.blancall.R.string.reminder_channels_some_off),
                            action = stringResource(com.ilyskyo.blancall.R.string.reminder_open_settings),
                            onAction = { openReminderNotificationSettings(context) }
                        )
                    }

                    Surface(
                        onClick = { openReminderNotificationSettings(context) },
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(com.ilyskyo.blancall.R.string.reminder_system_notification_settings),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface)
                            Text("▸", style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )

                    Surface(
                        onClick = {
                            val posted = NotificationHelper.showTest(context, nextAtText)
                            val message = when {
                                posted -> com.ilyskyo.blancall.R.string.reminder_test_sent
                                !notificationStatus.notificationsEnabled ->
                                    com.ilyskyo.blancall.R.string.notification_permission_required
                                // 系统通知开着却发不出去，只剩「提醒渠道被关」这一种可能
                                else -> com.ilyskyo.blancall.R.string.reminder_channels_some_off
                            }
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        },
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(com.ilyskyo.blancall.R.string.reminder_test_notification),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface)
                            Text("▸", style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Text(
                        stringResource(com.ilyskyo.blancall.R.string.reminder_schedule_note),
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // ── 提醒时间 ──
    AnimatedOverlayPresence(visible = showTimePicker) {
        TimePickerDialog(
            title = stringResource(com.ilyskyo.blancall.R.string.set_reminder_time),
            currentHour = hour,
            currentMinute = minute,
            onConfirm = { h, m ->
                ReminderPrefs.hour = h
                ReminderPrefs.minute = m
                showTimePicker = false
                reschedule()
            },
            onDismiss = { showTimePicker = false }
        )
    }

    // ── 免打扰起止：与提醒时间共用同一套分钟级选择器 ──
    AnimatedOverlayPresence(visible = showQuietStartPicker) {
        TimePickerDialog(
            title = stringResource(com.ilyskyo.blancall.R.string.reminder_quiet_hours),
            currentHour = quietStart / 60,
            currentMinute = quietStart % 60,
            onConfirm = { h, m ->
                ReminderPrefs.quietStartMinutes = h * 60 + m
                showQuietStartPicker = false
                reschedule()
            },
            onDismiss = { showQuietStartPicker = false }
        )
    }
    AnimatedOverlayPresence(visible = showQuietEndPicker) {
        TimePickerDialog(
            title = stringResource(com.ilyskyo.blancall.R.string.reminder_quiet_hours),
            currentHour = quietEnd / 60,
            currentMinute = quietEnd % 60,
            onConfirm = { h, m ->
                ReminderPrefs.quietEndMinutes = h * 60 + m
                showQuietEndPicker = false
                reschedule()
            },
            onDismiss = { showQuietEndPicker = false }
        )
    }

    // ── 自定义每日练习次数 ──
    AnimatedOverlayPresence(visible = showCustomGoalDialog) {
        BlancallAlertDialog(
            onDismissRequest = { showCustomGoalDialog = false },
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.custom_goal_title)) },
            text = {
                OutlinedTextField(
                    value = customGoalInput,
                    onValueChange = { input ->
                        customGoalInput = input.filter { it.isDigit() }.take(3)
                    },
                    label = { Text(stringResource(com.ilyskyo.blancall.R.string.custom_goal_label)) },
                    suffix = { Text(stringResource(com.ilyskyo.blancall.R.string.goal_times_unit)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            },
            confirmButton = {
                TextButton(
                    enabled = customGoalInput.toIntOrNull() != null,
                    onClick = {
                        customGoalInput.toIntOrNull()?.let {
                            ReminderPrefs.dailyPracticeGoal = it.coerceAtLeast(1)
                        }
                        showCustomGoalDialog = false
                    }
                ) { Text(stringResource(com.ilyskyo.blancall.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomGoalDialog = false }) {
                    Text(stringResource(com.ilyskyo.blancall.R.string.cancel))
                }
            }
        )
    }
}

// ========== 简易时间选择弹窗 ==========

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimePickerDialog(
    title: String,
    currentHour: Int,
    currentMinute: Int,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit
) {
    // 以 currentHour/currentMinute 为 key，避免外部时间变化时输入框仍显示旧值
    var hourText by remember(currentHour) { mutableStateOf(currentHour.toString().padStart(2, '0')) }
    var minuteText by remember(currentMinute) { mutableStateOf(currentMinute.toString().padStart(2, '0')) }

    BlancallAlertDialog(
        onDismissRequest = onDismiss,
        shape = SmoothRoundedCornerShape(20.dp),
        title = { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 手动输入区域
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(com.ilyskyo.blancall.R.string.hours_unit), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = hourText,
                            onValueChange = { v ->
                                if (v.length <= 2 && v.all { it.isDigit() }) {
                                    hourText = v
                                }
                            },
                            modifier = Modifier.width(80.dp),
                            singleLine = true,
                            placeholder = { Text("0-23", style = MaterialTheme.typography.bodySmall) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            shape = SmoothRoundedCornerShape(10.dp)
                        )
                    }
                    Text(" : ", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(com.ilyskyo.blancall.R.string.minutes_short), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = minuteText,
                            onValueChange = { v ->
                                if (v.length <= 2 && v.all { it.isDigit() }) {
                                    minuteText = v
                                }
                            },
                            modifier = Modifier.width(80.dp),
                            singleLine = true,
                            placeholder = { Text("0-59", style = MaterialTheme.typography.bodySmall) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            shape = SmoothRoundedCornerShape(10.dp)
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                // 快速预设（FlowRow 自动换行，避免挤压叠压）
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        stringResource(com.ilyskyo.blancall.R.string.preset_8am) to Pair(8, 0),
                        stringResource(com.ilyskyo.blancall.R.string.preset_1230pm) to Pair(12, 30),
                        stringResource(com.ilyskyo.blancall.R.string.preset_6pm) to Pair(18, 0),
                        stringResource(com.ilyskyo.blancall.R.string.preset_8pm) to Pair(20, 0),
                        stringResource(com.ilyskyo.blancall.R.string.preset_9pm) to Pair(21, 0)
                    ).forEach { (label, time) ->
                        val h = hourText.toIntOrNull() ?: -1
                        val m = minuteText.toIntOrNull() ?: -1
                        val isActive = h == time.first && m == time.second
                        AssistChip(
                            onClick = {
                                hourText = time.first.toString().padStart(2, '0')
                                minuteText = time.second.toString().padStart(2, '0')
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            shape = SmoothRoundedCornerShape(8.dp),
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = if (isActive)
                                    MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val h = (hourText.toIntOrNull() ?: currentHour).coerceIn(0, 23)
                    val m = (minuteText.toIntOrNull() ?: currentMinute).coerceIn(0, 59)
                    onConfirm(h, m)
                },
                shape = SmoothRoundedCornerShape(10.dp)
            ) { Text(stringResource(com.ilyskyo.blancall.R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(com.ilyskyo.blancall.R.string.cancel)) }
        }
    )
}

/**
 * 自适应单行文字：放不下时自动缩小字号，保证永远排在同一行（不换行）。
 * 用于选项卡/FilterChip 的 label，避免不同设备/字号下文字被挤成两行。
 */
@Composable
private fun AdaptiveChipLabel(text: String) {
    val style = MaterialTheme.typography.labelSmall
    var fontSize by remember(text) { mutableStateOf(style.fontSize) }
    Text(
        text = text,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        style = style.copy(fontSize = fontSize),
        onTextLayout = { result ->
            // 溢出时逐步缩小字号（下限 8sp），直到能单行放下
            if (result.hasVisualOverflow && fontSize.value > 8f) {
                fontSize = (fontSize.value - 0.5f).sp
            }
        }
    )
}

// ========== 赞赏区：会话级隐藏状态 / 赞赏码保存 ==========

/**
 * 设置页的**会话级**界面状态（只存在于内存，不随任何偏好落盘）。
 *
 * 赞赏区「隐藏该区域」按用户要求只对本次运行生效：藏起来之后本次使用不再出现，
 * 软件重新启动就自动恢复。所以它不能写进 AppPrefs（那会变成永久隐藏），也不能用
 * `remember`（离开设置页再回来就会被重新组合出来，与「本次使用」的承诺不符）。
 * 复位时机见 `MainActivity.onCreate`：只有真正重新启动（savedInstanceState == null）
 * 才清；系统因配置变化（主题、深色模式等）重建 Activity 时不清，免得刚藏好又冒出来。
 */
internal object SettingsSessionState {
    /** 赞赏区是否在本次运行中被隐藏 */
    var donationHidden by mutableStateOf(false)
}

/** 微信包名 */
private const val WECHAT_PACKAGE = "com.tencent.mm"

/**
 * 跳转微信。相册里的赞赏码要靠微信「扫一扫 → 从相册选取」才用得上，这里只负责把微信拉起来
 * —— 不硬编码「扫一扫」页的组件名（各版本组件名并不稳定，匹配不上会直接抛 ActivityNotFound，
 * 比停在微信首页更糟）。未安装微信时给一句提示，而不是静默失败。
 */
private fun launchWeChat(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(WECHAT_PACKAGE)
    if (intent == null) {
        Toast.makeText(context, R.string.donation_wechat_missing, Toast.LENGTH_SHORT).show()
        return
    }
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, R.string.donation_wechat_missing, Toast.LENGTH_SHORT).show()
    }
}

/**
 * 把赞赏码写进系统相册的 `Pictures/Blancall/`，成功返回给用户看的目录名，失败返回 null。
 *
 * Android 10+ 走 MediaStore：`IS_PENDING` 两段写（写完才对外可见，半张图不会进相册），无需任何权限；
 * Android 9 及以下没有 RELATIVE_PATH，只能直接写公共目录，因此需要 WRITE_EXTERNAL_STORAGE
 * （清单里已按 maxSdkVersion=28 声明，界面在调用前申请）。
 */
private fun saveDonationQrToGallery(context: Context): String? {
    val bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.appreciation_qr) ?: return null
    val fileName = "blancall_donation_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.png"
    val shownDir = "${Environment.DIRECTORY_PICTURES}/Blancall"
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, shownDir)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            val out = resolver.openOutputStream(uri) ?: return null
            out.use {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) return null
            }
            // 写入完成才解除 pending，此时这张图才会出现在相册里
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "Blancall"
            )
            if (!dir.exists() && !dir.mkdirs()) return null
            val file = File(dir, fileName)
            FileOutputStream(file).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
            }
            // 10 以下写公共目录不会被媒体库自动收录，得主动通知扫描
            @Suppress("DEPRECATION")
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
        }
        shownDir
    } catch (e: Exception) {
        // 日志串保持 ASCII：中文串字面量在 cjk-baseline.tsv 里是只减不增的棘轮，这条不是界面文案
        Log.w(TAG_DONATION, "donation image save to gallery failed", e)
        null
    } finally {
        bitmap.recycle()
    }
}

private const val TAG_DONATION = "DonationQr"

/**
 * 界面字号：无极滑杆 + 5% 刻度吸附。
 *
 * 拖动期间**只动本地值**（滑杆位置与百分比），松手才把字号写进 [AppearanceStore]。
 * 字号挂在整棵主题上，拖动时每帧上报会让全树按帧重组 —— 手感就是滑块发涩、跟不上手指。
 */
@Composable
private fun FontScaleSlider(current: Float) {
    var value by remember { mutableFloatStateOf(current) }
    var dragging by remember { mutableStateOf(false) }
    val stopHaptic = rememberHaptic(HapticTier.Toggle)
    var lastStop by remember { mutableStateOf(false) }

    // 外部变化（恢复备份 / 重新进入设置页）同步到滑杆；拖动期间不抢
    LaunchedEffect(current) {
        if (!dragging && abs(current - value) > 0.0005f) value = current
    }

    Column {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(com.ilyskyo.blancall.R.string.ui_font_scale),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(com.ilyskyo.blancall.R.string.ui_font_scale_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 16.dp))
            }
            Text("${(value * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = { raw ->
                dragging = true
                // 拖动中保留连续值（只在刻度附近吸附），否则 1% 一档会一跳十几像素
                val dragged = AppearanceStore.dragUiFontScale(raw)
                value = dragged
                val atStop = AppearanceStore.isFontScaleStop(dragged)
                if (atStop && !lastStop) stopHaptic()
                lastStop = atStop
            },
            onValueChangeFinished = {
                dragging = false
                lastStop = false
                // 松手再规整到 1%，存下的是干净值
                val settled = AppearanceStore.snapUiFontScale(value)
                value = settled
                AppearanceStore.preview { it.copy(uiFontScale = settled) }
                AppearanceStore.flush()
            },
            valueRange = AppearanceStore.MIN_SCALE..AppearanceStore.MAX_SCALE,
            // 不设 steps：连续滑动；刻度吸附由 snapUiFontScale 完成
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}


/** 设置页入口统一去重：快速双击不再把同一目的页压两层。 */
private fun androidx.navigation.NavController.navigateOnce(route: String) {
    navigate(route) { launchSingleTop = true }
}
