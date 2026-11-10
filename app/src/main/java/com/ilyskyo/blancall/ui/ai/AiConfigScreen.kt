// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.ai

import androidx.compose.foundation.background
import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.ilyskyo.blancall.ui.common.BlancallAlertDialog
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.ilyskyo.blancall.data.ai.AiChatProfile
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.data.ai.AiSearchProfile
import com.ilyskyo.blancall.ui.common.AmbientBackground
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.common.GlassButton
import com.ilyskyo.blancall.ui.common.GlassCard
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape

/**
 * AI 配置管理页：
 * - AI 对话配置：可创建多个，单选一个作为当前生效
 * - 联网搜索配置：同样支持多个与单选（支持 Tavily 与自定义服务）
 * 每个配置支持编辑、重命名、删除。
 */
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
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackButton(onClick = { navController.popBackStack() })
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(com.ilyskyo.blancall.R.string.ai_config_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 数据流向说明：用户有知情权，且这段话在真正填写请求地址的页面上最该出现
                item {
                    Text(
                        stringResource(com.ilyskyo.blancall.R.string.ai_config_privacy_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
                // ═══════ AI 对话配置 ═══════
                item {
                    Text(stringResource(com.ilyskyo.blancall.R.string.ai_chat_config_title), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp))
                }
                if (chatProfiles.isEmpty()) {
                    item {
                        EmptyConfigHint(stringResource(com.ilyskyo.blancall.R.string.ai_no_chat_config))
                    }
                } else {
                    items(chatProfiles, key = { it.id }) { profile ->
                        ChatProfileCard(
                            profile = profile,
                            active = profile.id == activeChatId,
                            onToggle = { AiConfigStore.setActiveChat(profile.id) },
                            onEdit = { navController.navigate("ai_profile_edit/chat?id=${profile.id}") },
                            onRename = { newName -> AiConfigStore.renameChatProfile(profile.id, newName) },
                            onDelete = { AiConfigStore.deleteChatProfile(profile.id) }
                        )
                    }
                }
                item {
                    GlassButton(
                        onClick = { navController.navigate("ai_profile_edit/chat") },
                        modifier = Modifier.fillMaxWidth().height(40.dp)
                    ) {
                        Text(stringResource(com.ilyskyo.blancall.R.string.ai_create_chat_config), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }

                item { Spacer(Modifier.height(8.dp)) }

                // ═══════ 联网搜索配置 ═══════
                item {
                    Text(stringResource(com.ilyskyo.blancall.R.string.ai_search_config_title), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp))
                }
                if (searchProfiles.isEmpty()) {
                    item {
                        EmptyConfigHint(stringResource(com.ilyskyo.blancall.R.string.ai_no_search_config))
                    }
                } else {
                    items(searchProfiles, key = { it.id }) { profile ->
                        SearchProfileCard(
                            profile = profile,
                            active = profile.id == activeSearchId,
                            onToggle = { AiConfigStore.setActiveSearch(profile.id) },
                            onEdit = { navController.navigate("ai_profile_edit/search?id=${profile.id}") },
                            onRename = { newName -> AiConfigStore.renameSearchProfile(profile.id, newName) },
                            onDelete = { AiConfigStore.deleteSearchProfile(profile.id) }
                        )
                    }
                }
                item {
                    GlassButton(
                        onClick = { navController.navigate("ai_profile_edit/search") },
                        modifier = Modifier.fillMaxWidth().height(40.dp)
                    ) {
                        Text(stringResource(com.ilyskyo.blancall.R.string.ai_create_search_config), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

/** 空状态提示 */
@Composable
private fun EmptyConfigHint(text: String) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(16.dp),
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Text(
            text,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** AI 对话配置卡片：开关式选中 + 编辑/重命名/删除 */
@Composable
private fun ChatProfileCard(
    profile: AiChatProfile,
    active: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit
) {
    ProfileCardFrame(active = active, onClick = onToggle) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        profile.name.ifBlank { stringResource(com.ilyskyo.blancall.R.string.ai_config_unnamed) },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (active) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = SmoothRoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        ) {
                            Text(stringResource(com.ilyskyo.blancall.R.string.ai_in_use), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "${profile.model} · ${profile.baseUrl}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            // 单选语义用 RadioButton：开关可以「关掉」，而这里必须始终有一个生效配置
            RadioButton(selected = active, onClick = onToggle)
        }
    }
    ProfileActions(
        currentName = profile.name,
        onEdit = onEdit,
        onRename = onRename,
        onDelete = onDelete
    )
}

/** 联网搜索配置卡片 */
@Composable
private fun SearchProfileCard(
    profile: AiSearchProfile,
    active: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit
) {
    ProfileCardFrame(active = active, onClick = onToggle) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        profile.name.ifBlank { stringResource(com.ilyskyo.blancall.R.string.ai_config_unnamed) },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (active) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = SmoothRoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        ) {
                            Text(stringResource(com.ilyskyo.blancall.R.string.ai_in_use), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                val providerLabel = if (profile.provider == "tavily") "Tavily" else profile.baseUrl
                Text(
                    "$providerLabel · ${if (profile.authStyle == "bearer") stringResource(com.ilyskyo.blancall.R.string.ai_auth_bearer_short) else stringResource(com.ilyskyo.blancall.R.string.ai_auth_body_short)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            RadioButton(selected = active, onClick = onToggle)
        }
    }
    ProfileActions(
        currentName = profile.name,
        onEdit = onEdit,
        onRename = onRename,
        onDelete = onDelete
    )
}

/** 配置卡片容器：点击整卡切换开关 */
@Composable
private fun ProfileCardFrame(
    active: Boolean,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = SmoothRoundedCornerShape(20.dp),
        containerColor = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else null,
        onClick = onClick
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/** 操作按钮行：编辑 / 重命名 / 删除 */
@Composable
private fun ProfileActions(
    currentName: String,
    onEdit: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit
) {
    var showRenameDialog by rememberSaveable { mutableStateOf(false) }
    var renameInput by rememberSaveable { mutableStateOf("") }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 0.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(onClick = { onEdit() }) {
            Text(stringResource(com.ilyskyo.blancall.R.string.edit), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary)
        }
        TextButton(onClick = {
            // 预填当前名字：重命名通常是微调，空白输入框会强迫用户凭记忆整段重打。
            renameInput = currentName
            showRenameDialog = true
        }) {
            Text(stringResource(com.ilyskyo.blancall.R.string.rename_action), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary)
        }
        TextButton(onClick = { showDeleteDialog = true }) {
            Text(stringResource(com.ilyskyo.blancall.R.string.delete), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error)
        }
    }

    AnimatedOverlayPresence(visible = showRenameDialog) {
        BlancallAlertDialog(
            onDismissRequest = { showRenameDialog = false },
            shape = SmoothRoundedCornerShape(24.dp),
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.rename_config_title)) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_new_nickname)) },
                    singleLine = true,
                    shape = SmoothRoundedCornerShape(10.dp)
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameInput.isNotBlank(),
                    onClick = {
                        onRename(renameInput)
                        showRenameDialog = false
                    }
                ) { Text(stringResource(com.ilyskyo.blancall.R.string.ai_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text(stringResource(com.ilyskyo.blancall.R.string.cancel)) }
            }
        )
    }

    AnimatedOverlayPresence(visible = showDeleteDialog) {
        BlancallAlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            shape = SmoothRoundedCornerShape(24.dp),
            title = { Text(stringResource(com.ilyskyo.blancall.R.string.delete_config_title)) },
            text = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_delete_config_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete()
                    showDeleteDialog = false
                }) { Text(stringResource(com.ilyskyo.blancall.R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text(stringResource(com.ilyskyo.blancall.R.string.cancel)) }
            }
        )
    }
}
