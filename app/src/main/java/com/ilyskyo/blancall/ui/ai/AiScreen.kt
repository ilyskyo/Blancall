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
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.ilyskyo.blancall.ui.common.CoachMark
import com.ilyskyo.blancall.ui.common.CoachShape
import com.ilyskyo.blancall.ui.common.coachAnchor
import com.ilyskyo.blancall.ui.common.rememberCoachAnchor
import com.ilyskyo.blancall.ui.common.AmbientBackground
import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import com.ilyskyo.blancall.ui.common.AppIcon
import com.ilyskyo.blancall.ui.common.AppIconKind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ilyskyo.blancall.data.ai.AiClient
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.data.ai.AiReplyNotifier
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.common.GlassDropdownMenu
import com.ilyskyo.blancall.ui.common.GlassMenuItem
import com.ilyskyo.blancall.ui.common.GlassMenuDivider
import com.ilyskyo.blancall.ui.common.GlassModalBottomSheet
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape
import com.ilyskyo.blancall.ui.viewmodel.AiViewModel

/**
 * AI 学习助手对话页：
 * - 顶部：文章标题（多篇显示跨文）+ 系统返回手势退出
 * - 中部：对话气泡列表（用户右 / AI 左，流式实时增长，错误红色提示）
 * - 底部：输入框 + 发送按钮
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        // 氛围光斑背景：让气泡/输入框透出层次（与首页/统计页统一玻璃语言）
        AmbientBackground()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
        ) {
            // ── 顶部标题栏（返回 + 标题 + 复制） ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = { navController.popBackStack() })
                Spacer(Modifier.width(12.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                // 复制对话与历史记录收进溢出菜单：两个长文字按钮在俄语下会把标题挤到只剩几个字
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        AppIcon(
                            kind = AppIconKind.MoreVert,
                            modifier = Modifier.size(22.dp),
                            contentDescription = moreActions
                        )
                    }
                    // 与其它页面 ⋯ 菜单同一套样式：GlassDropdownMenu / GlassMenuItem。
                    // 禁用项自己压暗文字（原生 DropdownMenuItem 的自动降透明不适用于玻璃菜单）。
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
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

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
            // 新消息/流式回答增长时自动滚动到底（用户手动上翻时不抢滚）
            LaunchedEffect(messages.size, messages.lastOrNull()?.content?.length, messages.lastOrNull()?.isStreaming) {
                if (messages.isEmpty() || !atBottom) return@LaunchedEffect
                if (messages.last().isStreaming) {
                    // 流式每来一段都会触发：必须瞬时滚动，animate 会被下一次增量不断打断
                    listState.scrollToItem(messages.size)
                } else {
                    listState.animateScrollToItem(messages.size)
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                modifier = Modifier.padding(start = 2.dp, top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MessageInlineAction(
                                    label = stringResource(com.ilyskyo.blancall.R.string.reader_select_copy),
                                    onClick = { copyMessage(msg.content) }
                                )
                                MessageInlineAction(
                                    label = stringResource(com.ilyskyo.blancall.R.string.ai_regenerate),
                                    onClick = { vm.regenerateFrom(msg.id) }
                                )
                            }
                        }
                    }
                }
                // 滚动锚点：不是消息，只用于「贴底」
                item(key = "bottom_anchor") { Spacer(Modifier.height(1.dp)) }
            }

            // ── 当前配置（切换后下一轮请求立即生效） ──
            if (activeChat != null) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    TextButton(
                        onClick = { configMenuOpen = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(
                            stringResource(com.ilyskyo.blancall.R.string.ai_chat_profile) + " · " +
                                activeChat.name.ifBlank {
                                    stringResource(com.ilyskyo.blancall.R.string.ai_config_unnamed)
                                },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 280.dp)
                        )
                        AppIcon(
                            kind = AppIconKind.ChevronRight,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
                                label = {
                                    Text(
                                        if (profile.id == activeChatId) {
                                            "$label · ${stringResource(com.ilyskyo.blancall.R.string.ai_in_use)}"
                                        } else label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                        GlassMenuDivider()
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
            }

            // ── 底部输入区 ──
            // 没配置可用对话时先给出口，别让用户打完一整段才在发送时看到错误
            if (!hasChatConfig) {
                Surface(
                    shape = SmoothRoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(com.ilyskyo.blancall.R.string.ai_chat_need_config),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { navController.navigate("ai_config") }) {
                            Text(
                                stringResource(com.ilyskyo.blancall.R.string.manage_arrow),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }
            // 发送过程状态提示（搜索中 / AI 回答中 / 搜索失败 / 正在停止）
            statusText?.let { st ->
                Text(
                    st,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            val editing = editingMessage
            // 修改某条提问：编辑条**替位**输入框（不是弹窗、也不是把原文塞进底部输入框），
            // 这样「改哪一条」和「改完会丢掉什么」都在同一个位置说清楚。
            if (editing != null) {
                EditMessageBar(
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
            } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { if (it.length <= 2000) input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(if (isSending) stringResource(com.ilyskyo.blancall.R.string.ai_answering_can_type) else stringResource(com.ilyskyo.blancall.R.string.ai_input_hint))
                    },
                    shape = SmoothRoundedCornerShape(16.dp),
                    maxLines = 3,
                    // 透明容器：玻璃输入框（氛围底透出）
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    ),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = {
                        // 未受理不清空输入：空消息/未就绪/正在发送都不能吞掉用户刚打的字
                        if (canSend && vm.send(input)) input = ""
                    })
                )
                Spacer(Modifier.width(8.dp))
                // 发送按钮：生成中变为停止（方形），可随时中止长回答
                FilledIconButton(
                    onClick = {
                        if (isSending) {
                            vm.stop()
                        } else if (vm.send(input)) {
                            input = ""
                        }
                    },
                    enabled = isSending || canSend,
                    modifier = Modifier
                        .size(48.dp)
                        .then(
                            if (isSending) Modifier.semantics { contentDescription = stopDescription }
                            else Modifier
                        ),
                    shape = SmoothRoundedCornerShape(16.dp)
                ) {
                    if (isSending) {
                        Box(
                            Modifier
                                .size(16.dp)
                                .clip(SmoothRoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.onPrimary)
                        )
                    } else {
                        AppIcon(
                        kind = AppIconKind.ArrowForward,
                        modifier = Modifier.size(22.dp),
                        tint = androidx.compose.material3.LocalContentColor.current,
                        contentDescription = stringResource(com.ilyskyo.blancall.R.string.ai_send)
                    )
                    }
                }
            }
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

/** 最后一条回答下方的常驻小动作（复制 / 重新生成）：文字按钮，不抢气泡的视觉重量 */
@Composable
private fun MessageInlineAction(label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.height(30.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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

    Surface(
        shape = SmoothRoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = androidx.compose.foundation.BorderStroke(
            0.5.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(com.ilyskyo.blancall.R.string.ai_edit_message_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                    AppIcon(
                        kind = AppIconKind.Close,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        contentDescription = stringResource(com.ilyskyo.blancall.R.string.cancel)
                    )
                }
            }
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                shape = SmoothRoundedCornerShape(12.dp),
                maxLines = 4,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() })
            )
            Row(
                modifier = Modifier.padding(top = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(com.ilyskyo.blancall.R.string.ai_edit_replace_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = onSend,
                    enabled = canSend,
                    modifier = Modifier.size(40.dp),
                    shape = SmoothRoundedCornerShape(14.dp)
                ) {
                    AppIcon(
                        kind = AppIconKind.ArrowForward,
                        modifier = Modifier.size(20.dp),
                        tint = LocalContentColor.current,
                        contentDescription = stringResource(com.ilyskyo.blancall.R.string.ai_send)
                    )
                }
            }
        }
    }
}

