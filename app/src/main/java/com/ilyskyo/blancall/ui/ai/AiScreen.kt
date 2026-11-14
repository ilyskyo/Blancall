// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.ai

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ilyskyo.blancall.data.ai.AiClient
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.data.ai.AiReplyNotifier
import com.ilyskyo.blancall.ui.common.AmbientBackground
import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import com.ilyskyo.blancall.ui.common.AppIcon
import com.ilyskyo.blancall.ui.common.AppIconKind
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.common.CoachMark
import com.ilyskyo.blancall.ui.common.CoachShape
import com.ilyskyo.blancall.ui.common.GlassDropdownMenu
import com.ilyskyo.blancall.ui.common.GlassMenuDivider
import com.ilyskyo.blancall.ui.common.GlassMenuItem
import com.ilyskyo.blancall.ui.common.GlassModalBottomSheet
import com.ilyskyo.blancall.ui.common.Motion
import com.ilyskyo.blancall.ui.common.MotionFade
import com.ilyskyo.blancall.ui.common.PressTier
import com.ilyskyo.blancall.ui.common.pressFeedback
import com.ilyskyo.blancall.ui.common.coachAnchor
import com.ilyskyo.blancall.ui.common.rememberCoachAnchor
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape
import com.ilyskyo.blancall.ui.viewmodel.AiViewModel
import kotlin.math.abs

/**
 * AI 学习助手对话页。
 *
 * 版式对齐主流聊天客户端（ChatGPT / Claude / Gemini）而不是「IM 气泡墙」：
 * - 顶部：返回 + 文章标题（副标题是可点的当前配置）+ 溢出菜单，**不画分割线**；
 * - 中部：AI 回答通栏铺开、用户消息右侧胶囊，消息之间靠留白分组；
 * - 底部：一整块输入胶囊（边框只由底色承担），发送是圆形的向上箭头；
 *   状态（搜索中 / 正在回答）落在回答该出现的位置，不再悬在输入框上方当一行小字。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiScreen(navController: NavController, articleIds: List<Long> = emptyList(), resumeSessionId: Long? = null) {
    val listAnchor = rememberCoachAnchor()
    val vm: AiViewModel = viewModel()
    val messages by vm.messages.collectAsState()
    val isSending by vm.isSending.collectAsState()
    val ready by vm.ready.collectAsState()
    val statusText by vm.statusText.collectAsState()
    val title by vm.title.collectAsState()
    // 保存草稿：字体缩放/进程重建后不该吞掉用户输入
    var input by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    // 文案一律经 LocalResources 读取：LocalContext 取资源会在配置切换时读到旧值（lint 也会拦）
    val resources = LocalResources.current

    val chatProfiles by AiConfigStore.chatProfilesFlow.collectAsState()
    val activeChatId by AiConfigStore.activeChatIdFlow.collectAsState()
    val activeChat = chatProfiles.find { it.id == activeChatId }
    // 本机/模拟器端点允许无 Key（Ollama / LM Studio）
    val hasChatConfig = activeChat != null &&
        (activeChat.apiKeyEnc.isNotBlank() || AiClient.isLocalEndpoint(activeChat.baseUrl))
    val canSend = ready && hasChatConfig && input.isNotBlank() && !isSending
    val stopDescription = stringResource(com.ilyskyo.blancall.R.string.ai_stop_generating)
    val moreActions = stringResource(com.ilyskyo.blancall.R.string.ai_more_actions)
    var menuOpen by remember { mutableStateOf(false) }
    var configMenuOpen by remember { mutableStateOf(false) }

    // 长按命中的消息 id → 操作面板（复制 / 编辑 / 重新生成）。
    // 存 id 而不是消息快照：流式期间消息内容一直在变，快照会拷到半截文本。
    var actionMessageId by remember { mutableStateOf<Long?>(null) }
    // 正在「修改」的那条用户消息 id；null 表示没在改。文本单独存一份，取消即丢弃。
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    val editingMessage = editingId?.let { id -> messages.firstOrNull { it.id == id && it.role == "user" } }
    // 被编辑的那条消息已经不在了（换了会话、被截断掉）：自动收起编辑条，别留一个对不上号的输入框
    LaunchedEffect(editingId, messages) {
        if (editingId != null && editingMessage == null) editingId = null
    }

    // 复制整段对话（含角色前缀，方便粘贴分享）
    val copyAll = {
        val text = messages.joinToString("\n") { m ->
            when (m.role) {
                "user" -> resources.getString(com.ilyskyo.blancall.R.string.ai_you_prefix) + m.content
                "error" -> resources.getString(com.ilyskyo.blancall.R.string.ai_error_prefix) + " " + m.content
                "notice" -> m.content
                else -> "Blancall：${m.content}"
            }
        }
        if (text.isNotBlank()) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText(resources.getString(com.ilyskyo.blancall.R.string.ai_chat_title), text))
            Toast.makeText(context, resources.getString(com.ilyskyo.blancall.R.string.ai_chat_copied), Toast.LENGTH_SHORT).show()
        }
    }

    // 复制单条消息（长按菜单 / 操作行共用）
    val copyMessage: (String) -> Unit = { text ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(resources.getString(com.ilyskyo.blancall.R.string.ai_message), text))
        Toast.makeText(context, resources.getString(com.ilyskyo.blancall.R.string.ai_copied), Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(articleIds, resumeSessionId) {
        if (resumeSessionId != null) {
            // 从历史会话恢复（继续对话）
            vm.resumeSession(resumeSessionId)
            // 从完成通知点进来：内容已经看到，撤掉那条通知
            AiReplyNotifier.cancel(context, resumeSessionId)
        } else {
            vm.initContext(articleIds)
        }
    }

    // AI 回复完成通知依赖 Android 13+ 的通知权限；在真正开始一次回复时申请，
    // 比一进页面就弹权限框更贴近用户当下正在做的事。每次进入对话页最多问一次，
    // 用户拒绝后不再在每次发送时重复弹系统框（会变成骚扰，且系统也会自动拒绝）。
    var askedNotificationPermission by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(isSending) {
        if (!isSending || askedNotificationPermission) return@LaunchedEffect
        askedNotificationPermission = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val lastMessage = messages.lastOrNull()
    // 「正在思考」占位：还没吐出任何字符时才显示 —— 一旦开始流式，正文自带光标，不需要再挂一行状态。
    val showTyping = isSending && (lastMessage == null || lastMessage.role != "assistant" || lastMessage.content.isBlank())
    val typingLabel = statusText ?: stringResource(com.ilyskyo.blancall.R.string.ai_answering)
    val unnamedProfile = stringResource(com.ilyskyo.blancall.R.string.ai_config_unnamed)
    val profileLabel = activeChat?.name?.ifBlank { unnamedProfile }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        AmbientBackground()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
        ) {
            // ── 顶栏：返回 + 标题 / 当前配置 + ⋯（无分割线，内容直接从标题下开始） ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = { navController.popBackStack() })
                Box(Modifier.weight(1f)) {
                    // 标题块整体可点：主标题说明「在聊哪篇文章」，副标题说明「用的哪份配置」，
                    // 点它换配置 —— 比在列表和输入框之间悬一行「对话配置 · ds ›」干净得多。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SmoothRoundedCornerShape(12.dp))
                            .clickable(
                                enabled = chatProfiles.isNotEmpty(),
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { configMenuOpen = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (profileLabel != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.ai_assistant_name) + " · " + profileLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                AppIcon(
                                    kind = AppIconKind.ChevronDown,
                                    modifier = Modifier
                                        .padding(start = 2.dp)
                                        .size(13.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                    // 与其它页面 ⋯ 菜单同一套玻璃样式。
                    GlassDropdownMenu(
                        expanded = configMenuOpen,
                        onDismissRequest = { configMenuOpen = false }
                    ) {
                        chatProfiles.forEach { profile ->
                            val label = profile.name.ifBlank {
                                stringResource(com.ilyskyo.blancall.R.string.ai_config_unnamed)
                            }
                            GlassMenuItem(
                                onClick = {
                                    configMenuOpen = false
                                    AiConfigStore.setActiveChat(profile.id)
                                },
                                leadingIcon = if (profile.id == activeChatId) {
                                    {
                                        AppIcon(
                                            kind = AppIconKind.Check,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                } else null,
                                label = {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                        if (chatProfiles.isNotEmpty()) GlassMenuDivider()
                        GlassMenuItem(
                            onClick = {
                                configMenuOpen = false
                                navController.navigate("ai_config")
                            },
                            label = {
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.ai_config_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        )
                    }
                }
                // 溢出菜单：历史对话 / 复制整段
                Box {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { menuOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        AppIcon(
                            kind = AppIconKind.MoreVert,
                            modifier = Modifier.size(21.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                            contentDescription = moreActions
                        )
                    }
                    val enabledColor = MaterialTheme.colorScheme.onSurface
                    val disabledColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    GlassDropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false }
                    ) {
                        GlassMenuItem(
                            onClick = {
                                menuOpen = false
                                navController.navigate("ai_history")
                            },
                            label = {
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.ai_history_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = enabledColor
                                )
                            }
                        )
                        GlassMenuItem(
                            onClick = {
                                menuOpen = false
                                copyAll()
                            },
                            enabled = messages.isNotEmpty(),
                            label = {
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.ai_copy_chat),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (messages.isNotEmpty()) enabledColor else disabledColor
                                )
                            }
                        )
                        // 「编辑 / 重新生成」不放在这里：它们是**某一条消息**上的操作，
                        // 塞进整页菜单只能作用到最后一条，语义含混。入口见长按菜单与
                        // 最后一条回答下方的操作行。
                    }
                }
            }

            // ── 对话消息列表 ──
            val listState = rememberLazyListState()
            // 末尾有 1dp 锚点：滚到它才是真正贴底。旧实现滚到最后一条消息的「开头」，
            // 回答一旦超过一屏，新字会一直长在屏幕下方而视图不动。
            val atBottom by remember {
                derivedStateOf {
                    val info = listState.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
                    last.index >= info.totalItemsCount - 1
                }
            }
            val tailIndex = messages.size + if (showTyping) 1 else 0
            // 新消息/流式回答增长时自动滚动到底（用户手动上翻时不抢滚）
            LaunchedEffect(messages.size, lastMessage?.content?.length, lastMessage?.isStreaming, showTyping) {
                if (messages.isEmpty() || !atBottom) return@LaunchedEffect
                if (lastMessage?.isStreaming == true) {
                    // 流式每来一段都会触发：必须瞬时滚动，animate 会被下一次增量不断打断
                    listState.scrollToItem(tailIndex)
                } else {
                    listState.animateScrollToItem(tailIndex)
                }
            }
            // 「长按消息复制」：AI 气泡是长按交互，但气泡本身没有任何提示
            CoachMark(
                coachKey = "ai_bubble_long_press",
                anchor = listAnchor,
                title = stringResource(com.ilyskyo.blancall.R.string.coach_ai_bubble_title),
                body = stringResource(com.ilyskyo.blancall.R.string.coach_ai_bubble_body),
                shape = CoachShape.Card,
                enabled = messages.isNotEmpty(),
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                // 与底部输入胶囊同为 16dp：整页只有一条左边线，正文和输入框不会错开
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 最后一条已完成回答：它下方常驻「复制 / 重新生成」，不必长按也能找到
                val lastAnswerId = messages.lastOrNull {
                    it.role == "assistant" && !it.isStreaming && it.content.isNotBlank()
                }?.id
                items(messages, key = { it.id }) { msg ->
                    // 长按回调按消息 id 记忆：否则每次重组都会造一个新 lambda，
                    // pointerInput 的 key 随之变化 → 手势中途被重建，长按断掉
                    val openActions: (() -> Unit)? = if (msg.role == "user" || msg.role == "assistant") {
                        remember(msg.id) { { actionMessageId = msg.id } }
                    } else null
                    Column(Modifier.fillMaxWidth()) {
                        // 首条气泡锚点：长按复制的指引圈只圈第一条（圈整块列表等于没圈）
                        Box(if (msg.id == messages.firstOrNull()?.id) Modifier.coachAnchor(listAnchor) else Modifier) {
                            AiBubble(
                                role = msg.role,
                                content = msg.content,
                                isStreaming = msg.isStreaming,
                                // 只有真实对话消息才有操作菜单；错误/提示气泡走自己的按钮
                                onLongClick = openActions,
                                onRetry = if (msg.role == "error" && msg.retryable && !isSending) {
                                    ({ vm.retryLast(msg.id) })
                                } else null
                            )
                        }
                        if (msg.id == lastAnswerId && !isSending) {
                            Row(
                                modifier = Modifier.padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MessageActionIcon(
                                    kind = AppIconKind.Copy,
                                    label = stringResource(com.ilyskyo.blancall.R.string.reader_select_copy),
                                    onClick = { copyMessage(msg.content) }
                                )
                                MessageActionIcon(
                                    kind = AppIconKind.Refresh,
                                    label = stringResource(com.ilyskyo.blancall.R.string.ai_regenerate),
                                    onClick = { vm.regenerateFrom(msg.id) }
                                )
                            }
                        }
                    }
                }
                // 「正在联网搜索 / 正在回答」：落在 AI 回答本来的位置上，输入框上方不再挂一行状态字
                if (showTyping) {
                    item(key = "typing") { TypingRow(typingLabel) }
                }
                // 滚动锚点：不是消息，只用于「贴底」
                item(key = "bottom_anchor") { Spacer(Modifier.height(1.dp)) }
            }

            // ── 底部：输入胶囊 / 未配置时的配置卡 / 编辑提问条 ──
            val editing = editingMessage
            val setupSrc = remember { MutableInteractionSource() }
            when {
                editing != null -> EditMessageBar(
                    value = editValue,
                    onValueChange = { if (it.text.length <= 2000) editValue = it },
                    canSend = ready && hasChatConfig && !isSending && editValue.text.isNotBlank(),
                    onCancel = { editingId = null },
                    onSend = {
                        if (vm.editMessage(editing.id, editValue.text)) {
                            editingId = null
                            editValue = TextFieldValue("")
                        }
                    }
                )

                // 没配置可用对话时，输入位换成一张直达配置的卡：
                // 别让用户打完一整段才在发送时看到错误，也别在输入框上方再叠一行提示。
                !hasChatConfig -> Surface(
                    shape = SmoothRoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(top = 4.dp, bottom = 10.dp)
                        .clip(SmoothRoundedCornerShape(24.dp))
                        .pressFeedback(setupSrc, PressTier.Card)
                        .clickable(
                            interactionSource = setupSrc,
                            indication = null
                        ) { navController.navigate("ai_config") }
                ) {
                    Row(
                        Modifier.padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(com.ilyskyo.blancall.R.string.ai_chat_need_config),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(com.ilyskyo.blancall.R.string.manage_arrow),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                else -> ChatComposer(
                    value = input,
                    onValueChange = { if (it.length <= 2000) input = it },
                    hint = stringResource(com.ilyskyo.blancall.R.string.ai_input_hint),
                    isSending = isSending,
                    canSend = canSend,
                    stopDescription = stopDescription,
                    sendDescription = stringResource(com.ilyskyo.blancall.R.string.ai_send),
                    onSend = { if (vm.send(input)) input = "" },
                    onStop = { vm.stop() }
                )
            }

            // ── 长按消息后的操作面板 ──
            AnimatedOverlayPresence(target = actionMessageId) { targetId ->
                // 每次都按 id 重新取一次：复制到的永远是最新文本
                val target = messages.firstOrNull { it.id == targetId }
                if (target == null) return@AnimatedOverlayPresence
                val canEdit = target.role == "user" && !isSending
                val canRegenerate = target.role == "assistant" && !isSending && !target.isStreaming
                GlassModalBottomSheet(onDismissRequest = { actionMessageId = null }) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        GlassMenuItem(
                            onClick = {
                                actionMessageId = null
                                copyMessage(target.content)
                            },
                            leadingIcon = {
                                AppIcon(
                                    kind = AppIconKind.Copy,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            label = {
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.reader_select_copy),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        )
                        if (canEdit) {
                            GlassMenuDivider()
                            GlassMenuItem(
                                onClick = {
                                    actionMessageId = null
                                    editValue = TextFieldValue(
                                        target.content,
                                        selection = TextRange(target.content.length)
                                    )
                                    editingId = target.id
                                },
                                leadingIcon = {
                                    AppIcon(
                                        kind = AppIconKind.Edit,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                label = {
                                    Text(
                                        stringResource(com.ilyskyo.blancall.R.string.edit),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            )
                        }
                        if (canRegenerate) {
                            GlassMenuDivider()
                            GlassMenuItem(
                                onClick = {
                                    actionMessageId = null
                                    vm.regenerateFrom(target.id)
                                },
                                leadingIcon = {
                                    AppIcon(
                                        kind = AppIconKind.Refresh,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                label = {
                                    Text(
                                        stringResource(com.ilyskyo.blancall.R.string.ai_regenerate),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 输入胶囊：只有一块圆角底，不描边。
 *
 * 描边输入框 + 独立方形发送键是设置页的表单语言；聊天页的输入区应该是「一整块」，
 * 发送键长在它内部 —— 这也是 ChatGPT / Claude / Gemini 的共同处理。
 */
@Composable
private fun ChatComposer(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    isSending: Boolean,
    canSend: Boolean,
    stopDescription: String,
    sendDescription: String,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val container by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (focused) 0.8f else 0.55f),
        animationSpec = MotionFade.color(MotionFade.enter),
        label = "composerContainer"
    )
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        color = MaterialTheme.colorScheme.onSurface
    )
    Surface(
        shape = SmoothRoundedCornerShape(24.dp),
        color = container,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 10.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 9.dp, bottom = 9.dp)
            ) {
                if (value.isEmpty()) {
                    Text(
                        hint,
                        style = bodyStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = bodyStyle,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                )
            }
            Spacer(Modifier.width(8.dp))
            SendButton(
                isSending = isSending,
                enabled = canSend,
                stopDescription = stopDescription,
                sendDescription = sendDescription,
                onSend = onSend,
                onStop = onStop
            )
        }
    }
}

/** 发送 / 停止：圆形实心，空输入时压成低对比的底片而不是整颗变灰。 */
@Composable
private fun SendButton(
    isSending: Boolean,
    enabled: Boolean,
    stopDescription: String,
    sendDescription: String,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    val active = isSending || enabled
    val bg = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    }
    val fg = if (active) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
    }
    val src = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(bg)
            .pressFeedback(src, PressTier.Plain, enabled = active)
            .clickable(
                interactionSource = src,
                indication = null,
                enabled = active
            ) { if (isSending) onStop() else onSend() }
            .semantics {
                if (isSending) contentDescription = stopDescription
            },
        contentAlignment = Alignment.Center
    ) {
        if (isSending) {
            Box(
                Modifier
                    .size(11.dp)
                    .clip(SmoothRoundedCornerShape(2.dp))
                    .background(fg)
            )
        } else {
            AppIcon(
                kind = AppIconKind.ArrowUp,
                modifier = Modifier.size(20.dp),
                tint = fg,
                contentDescription = sendDescription
            )
        }
    }
}

/** 最后一条回答下方的常驻小动作：图标 + 无障碍描述，不抢正文的视觉重量。 */
@Composable
private fun MessageActionIcon(kind: AppIconKind, label: String, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .pressFeedback(src, PressTier.Plain)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        AppIcon(
            kind = kind,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            contentDescription = label
        )
    }
}

/**
 * 「正在思考 / 正在联网搜索」：三个呼吸圆点 + 一行状态。
 *
 * 不用 InfiniteTransition（动效词表禁用），用 Animatable 来回跑 alpha —— 仍在
 * MotionFade 的时长体系里，减动效时退化成静态三点。
 */
@Composable
private fun TypingRow(text: String) {
    val phase = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (Motion.reduced) {
            phase.snapTo(0.5f)
            return@LaunchedEffect
        }
        while (true) {
            phase.animateTo(1f, MotionFade.alpha(620))
            phase.animateTo(0f, MotionFade.alpha(620))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { index ->
            val t = (phase.value + index * 0.2f) % 1f
            val alpha = 0.25f + 0.55f * (1f - abs(t * 2f - 1f))
            Box(
                Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
            )
            Spacer(Modifier.width(4.dp))
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 修改提问的编辑条：**替位**底部输入框显示。
 *
 * 与聊天客户端同一套语义：发送 = 用这段新文本替换那条提问，它之后的问答全部作废。
 * 所以说明文字就写在发送键左边，不另弹确认框（每一步都能在气泡列表里直接看到结果）。
 */
@Composable
private fun EditMessageBar(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    canSend: Boolean,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    // 进编辑态即聚焦并弹键盘：这一步本来就是为了「改字」，不该再点一次输入框
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    val bodyStyle: TextStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        color = MaterialTheme.colorScheme.onSurface
    )

    Surface(
        shape = SmoothRoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 10.dp)
    ) {
        Column(Modifier.padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(com.ilyskyo.blancall.R.string.ai_edit_message_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                val cancelSrc = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .pressFeedback(cancelSrc, PressTier.Plain)
                        .clickable(interactionSource = cancelSrc, indication = null, onClick = onCancel),
                    contentAlignment = Alignment.Center
                ) {
                    AppIcon(
                        kind = AppIconKind.Close,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        contentDescription = stringResource(com.ilyskyo.blancall.R.string.cancel)
                    )
                }
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = bodyStyle,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .padding(vertical = 6.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(com.ilyskyo.blancall.R.string.ai_edit_replace_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                SendButton(
                    isSending = false,
                    enabled = canSend,
                    stopDescription = "",
                    sendDescription = stringResource(com.ilyskyo.blancall.R.string.ai_send),
                    onSend = onSend,
                    onStop = {}
                )
            }
        }
    }
}
