// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.ai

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.data.ai.AiSearchProfile
import com.ilyskyo.blancall.ui.common.AmbientBackground
import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import com.ilyskyo.blancall.ui.common.AppIcon
import com.ilyskyo.blancall.ui.common.AppIconKind
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.common.BlancallAlertDialog
import com.ilyskyo.blancall.ui.common.GlassCard
import com.ilyskyo.blancall.ui.common.GlassMenuDivider
import com.ilyskyo.blancall.ui.common.GlassMenuItem
import com.ilyskyo.blancall.ui.common.GlassModalBottomSheet
import com.ilyskyo.blancall.ui.common.PressTier
import com.ilyskyo.blancall.ui.common.pressFeedback
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape

/**
 * AI 配置管理页：对话配置与联网搜索配置各自一份列表，各自单选一个生效。
 *
 * 版式：顶栏只有返回 + 标题；「新建」是分组标题右侧的一个 ＋（两组建的是不同东西，
 * 顶栏放一个 ＋ 表达不了）；每个配置是一行卡片，整行点按即切换，
 * 编辑 / 重命名 / 删除收进行尾 ⋯ —— 三颗常驻文字按钮比配置名还抢眼，是这个页最脏的地方。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiConfigScreen(navController: NavController) {
    val chatProfiles by AiConfigStore.chatProfilesFlow.collectAsState()
    val activeChatId by AiConfigStore.activeChatIdFlow.collectAsState()
    val searchProfiles by AiConfigStore.searchProfilesFlow.collectAsState()
    val activeSearchId by AiConfigStore.activeSearchIdFlow.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        AmbientBackground()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = { navController.popBackStack() })
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(com.ilyskyo.blancall.R.string.ai_config_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 数据流向说明：用户有知情权，且这段话在真正填写请求地址的页面上最该出现
                item {
                    Text(
                        stringResource(com.ilyskyo.blancall.R.string.ai_config_privacy_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }

                // ═══════ AI 对话配置 ═══════
                item {
                    SectionHeader(
                        title = stringResource(com.ilyskyo.blancall.R.string.ai_chat_config_title),
                        createLabel = stringResource(com.ilyskyo.blancall.R.string.ai_create_chat_config),
                        onCreate = { navController.navigate("ai_profile_edit/chat") }
                    )
                }
                if (chatProfiles.isEmpty()) {
                    item { EmptyConfigHint(stringResource(com.ilyskyo.blancall.R.string.ai_no_chat_config)) }
                } else {
                    items(chatProfiles, key = { it.id }) { profile ->
                        ProfileRow(
                            title = profile.name.ifBlank {
                                stringResource(com.ilyskyo.blancall.R.string.ai_config_unnamed)
                            },
                            subtitle = listOf(profile.model, profile.baseUrl)
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                            active = profile.id == activeChatId,
                            onSelect = { AiConfigStore.setActiveChat(profile.id) },
                            onEdit = { navController.navigate("ai_profile_edit/chat?id=${profile.id}") },
                            onRename = { newName -> AiConfigStore.renameChatProfile(profile.id, newName) },
                            onDelete = { AiConfigStore.deleteChatProfile(profile.id) }
                        )
                    }
                }

                item { Spacer(Modifier.height(10.dp)) }

                // ═══════ 联网搜索配置 ═══════
                item {
                    SectionHeader(
                        title = stringResource(com.ilyskyo.blancall.R.string.ai_search_config_title),
                        createLabel = stringResource(com.ilyskyo.blancall.R.string.ai_create_search_config),
                        onCreate = { navController.navigate("ai_profile_edit/search") }
                    )
                }
                if (searchProfiles.isEmpty()) {
                    item { EmptyConfigHint(stringResource(com.ilyskyo.blancall.R.string.ai_no_search_config)) }
                } else {
                    items(searchProfiles, key = { it.id }) { profile ->
                        ProfileRow(
                            title = profile.name.ifBlank {
                                stringResource(com.ilyskyo.blancall.R.string.ai_config_unnamed)
                            },
                            subtitle = searchSubtitle(profile),
                            active = profile.id == activeSearchId,
                            onSelect = { AiConfigStore.setActiveSearch(profile.id) },
                            onEdit = { navController.navigate("ai_profile_edit/search?id=${profile.id}") },
                            onRename = { newName -> AiConfigStore.renameSearchProfile(profile.id, newName) },
                            onDelete = { AiConfigStore.deleteSearchProfile(profile.id) }
                        )
                    }
                }
            }
        }
    }
}

/** 搜索配置的副标题：服务商 + 端点/鉴权方式（DeepSeek 走 Bearer 且端点固定，不必再念一遍地址） */
@Composable
private fun searchSubtitle(profile: AiSearchProfile): String {
    val providerLabel = when (profile.provider) {
        "tavily" -> "Tavily"
        "deepseek" -> stringResource(com.ilyskyo.blancall.R.string.ai_provider_deepseek)
        else -> profile.baseUrl
    }
    val authLabel = stringResource(
        if (profile.authStyle == "bearer") com.ilyskyo.blancall.R.string.ai_auth_bearer_short
        else com.ilyskyo.blancall.R.string.ai_auth_body_short
    )
    return if (profile.provider == "deepseek") providerLabel else "$providerLabel · $authLabel"
}

/** 分组标题 + 右侧「新建」＋。两组建的是不同东西，所以入口贴着各自的标题。 */
@Composable
private fun SectionHeader(title: String, createLabel: String, onCreate: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        val src = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .pressFeedback(src, PressTier.Plain)
                .clickable(interactionSource = src, indication = null, onClick = onCreate),
            contentAlignment = Alignment.Center
        ) {
            AppIcon(
                kind = AppIconKind.Add,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
                contentDescription = createLabel
            )
        }
    }
}

/** 空状态提示 */
@Composable
private fun EmptyConfigHint(text: String) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(16.dp),
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 一行配置：整行点按 = 切换生效，行尾 ⋯ = 编辑 / 重命名 / 删除。
 *
 * 不用 RadioButton：「使用中」这件事用右侧一个对勾表达就够，
 * 单选圆点在列表里像表单控件，且和「点整行切换」的手势重复。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileRow(
    title: String,
    subtitle: String,
    active: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit
) {
    var actionsOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }
    var deleteOpen by remember { mutableStateOf(false) }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(16.dp),
        containerColor = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        },
        onClick = onSelect
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (active) {
                AppIcon(
                    kind = AppIconKind.Check,
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .size(17.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            val moreSrc = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .pressFeedback(moreSrc, PressTier.Plain)
                    .clickable(interactionSource = moreSrc, indication = null) { actionsOpen = true },
                contentAlignment = Alignment.Center
            ) {
                AppIcon(
                    kind = AppIconKind.MoreVert,
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            }
        }
    }

    AnimatedOverlayPresence(visible = actionsOpen) {
        GlassModalBottomSheet(onDismissRequest = { actionsOpen = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                GlassMenuItem(
                    onClick = {
                        actionsOpen = false
                        onEdit()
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
                GlassMenuDivider()
                GlassMenuItem(
                    onClick = {
                        actionsOpen = false
                        // 预填当前名字：重命名通常是微调，空白输入框会强迫用户凭记忆整段重打。
                        renameInput = title
                        renameOpen = true
                    },
                    leadingIcon = {
                        AppIcon(
                            kind = AppIconKind.SwapHoriz,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    label = {
                        Text(
                            stringResource(com.ilyskyo.blancall.R.string.rename_action),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                )
                GlassMenuDivider()
                GlassMenuItem(
                    onClick = {
                        actionsOpen = false
                        deleteOpen = true
                    },
                    leadingIcon = {
                        AppIcon(
                            kind = AppIconKind.Close,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    label = {
                        Text(
                            stringResource(com.ilyskyo.blancall.R.string.delete),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                )
            }
        }
    }

    AnimatedOverlayPresence(visible = renameOpen) {
        BlancallAlertDialog(
            onDismissRequest = { renameOpen = false },
            shape = SmoothRoundedCornerShape(24.dp),
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.rename_config_title)) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_new_nickname)) },
                    singleLine = true,
                    shape = SmoothRoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameInput.isNotBlank(),
                    onClick = {
                        onRename(renameInput)
                        renameOpen = false
                    }
                ) { Text(stringResource(com.ilyskyo.blancall.R.string.ai_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) {
                    Text(stringResource(com.ilyskyo.blancall.R.string.cancel))
                }
            }
        )
    }

    AnimatedOverlayPresence(visible = deleteOpen) {
        BlancallAlertDialog(
            onDismissRequest = { deleteOpen = false },
            shape = SmoothRoundedCornerShape(24.dp),
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.delete_config_title)) },
            text = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_delete_config_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete()
                    deleteOpen = false
                }) {
                    Text(
                        stringResource(com.ilyskyo.blancall.R.string.delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteOpen = false }) {
                    Text(stringResource(com.ilyskyo.blancall.R.string.cancel))
                }
            }
        )
    }
}
