// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.ilyskyo.blancall.data.ai.AiClient
import com.ilyskyo.blancall.data.ai.AiConfigStore
import com.ilyskyo.blancall.ui.common.AmbientBackground
import com.ilyskyo.blancall.ui.common.BackButton
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI

/** 「测试连接」的三种状态（仅对话配置） */
private sealed interface ConnectionTestState {
    data object Testing : ConnectionTestState
    /** [latencyMs] 用于给出「确实打通了」的可观察证据 */
    data class Success(val latencyMs: Long) : ConnectionTestState
    data class Failed(val message: String) : ConnectionTestState
}

/**
 * 地址校验：返回错误资源号，null 表示可用。
 * 与 network_security_config.xml 同口径：只有本机/模拟器允许 http，其余必须 https。
 */
private fun endpointProblem(raw: String): Int? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    if (!text.startsWith("http://") && !text.startsWith("https://")) {
        return com.ilyskyo.blancall.R.string.ai_endpoint_invalid
    }
    if (runCatching { URI(text).host }.getOrNull().isNullOrBlank()) {
        return com.ilyskyo.blancall.R.string.ai_endpoint_invalid
    }
    if (text.startsWith("http://") && !AiClient.isLocalEndpoint(text)) {
        return com.ilyskyo.blancall.R.string.ai_endpoint_cleartext
    }
    return null
}

/**
 * 耗时的人类可读写法：短于 1 秒给毫秒（382 ms），否则给秒并保留一位小数（3.8 s）。
 * 单位用拉丁缩写，避免在英文资源里出现「数字 + 以 s 结尾的名词」而被 plurals 棘轮拦下。
 */
private fun formatLatency(ms: Long): String =
    if (ms < 1000) "$ms ms"
    else String.format(java.util.Locale.getDefault(), "%.1f s", ms / 1000.0)

/**
 * AI 配置编辑页：新建 / 编辑对话配置或搜索配置。
 *
 * 参数：
 * - type: "chat" 对话配置 / "search" 搜索配置
 * - id: 编辑的配置 id；为空表示新建
 */
@Composable
fun AiProfileEditScreen(
    navController: NavController,
    type: String,
    profileId: String?
) {
    val isChat = type == "chat"
    val existingChat = remember(profileId) {
        if (isChat) AiConfigStore.chatProfilesFlow.value.find { it.id == profileId } else null
    }
    val existingSearch = remember(profileId) {
        if (!isChat) AiConfigStore.searchProfilesFlow.value.find { it.id == profileId } else null
    }

    var name by remember { mutableStateOf(existingChat?.name ?: existingSearch?.name ?: "") }
    var baseUrl by remember { mutableStateOf(existingChat?.baseUrl ?: existingSearch?.baseUrl ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(existingChat?.model ?: "") }
    var contextTokens by remember { mutableStateOf(existingChat?.contextTokens ?: 0) }
    var provider by remember { mutableStateOf(existingSearch?.provider ?: "tavily") }
    var authStyle by remember { mutableStateOf(existingSearch?.authStyle ?: "body") }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    var testState by remember { mutableStateOf<ConnectionTestState?>(null) }

    val isEditing = profileId != null
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 字段一变就清掉上次测试结果，避免「改了地址还显示旧的成功」
    LaunchedEffect(name, baseUrl, apiKey, model) { testState = null }

    val urlProblem = when {
        isChat -> endpointProblem(baseUrl)
        provider == "custom" -> endpointProblem(baseUrl)
        else -> null
    }
    val hasStoredKey = if (isChat) existingChat?.apiKeyEnc?.isNotBlank() == true
    else existingSearch?.apiKeyEnc?.isNotBlank() == true
    val keyReady = when {
        apiKey.isNotBlank() -> true
        isChat -> AiClient.isLocalEndpoint(baseUrl) || (isEditing && hasStoredKey)
        provider == "tavily" -> isEditing && hasStoredKey
        else -> true // 自定义搜索允许无鉴权服务
    }
    val testKeyAvailable = apiKey.isNotBlank() || AiClient.isLocalEndpoint(baseUrl) ||
        (isEditing && hasStoredKey)
    val canTest = isChat && baseUrl.isNotBlank() && model.isNotBlank() &&
        urlProblem == null && testKeyAvailable
    val canSave = name.isNotBlank() && urlProblem == null && keyReady &&
        if (isChat) baseUrl.isNotBlank() && model.isNotBlank()
        else if (provider == "custom") baseUrl.isNotBlank() else true

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            // 表单最后一栏（API Key）本来就贴着底栏，edge-to-edge 下 adjustResize 实测零位移，
            // 没有这一条键盘会把它整条盖掉（与 AiScreen / PracticeScreen 同一处理）
            .imePadding()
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
                    stringResource(if (isEditing) { if (isChat) com.ilyskyo.blancall.R.string.ai_edit_chat_profile else com.ilyskyo.blancall.R.string.ai_edit_search_profile } else { if (isChat) com.ilyskyo.blancall.R.string.ai_new_chat_profile else com.ilyskyo.blancall.R.string.ai_new_search_profile }),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                // ── 配置昵称 ──
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_nickname)) },
                    supportingText = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_nickname_hint)) },
                    singleLine = true,
                    shape = SmoothRoundedCornerShape(10.dp)
                )
                Spacer(Modifier.height(12.dp))

                if (isChat) {
                    // ── AI 对话配置 ──
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_api_url)) },
                        supportingText = {
                            Text(
                                stringResource(urlProblem ?: com.ilyskyo.blancall.R.string.ai_api_url_hint),
                                color = if (urlProblem != null) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        isError = urlProblem != null,
                        singleLine = true,
                        shape = SmoothRoundedCornerShape(10.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (isEditing) stringResource(com.ilyskyo.blancall.R.string.ai_api_key_keep) else stringResource(com.ilyskyo.blancall.R.string.ai_api_key)) },
                        supportingText = when {
                            AiClient.isLocalEndpoint(baseUrl) -> ({
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.ai_api_key_local_optional),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            })
                            apiKey.isBlank() && !(isEditing && hasStoredKey) -> ({
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.ai_api_key_required),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            })
                            else -> null
                        },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showKey = !showKey }) {
                                Text(
                                    stringResource(
                                        if (showKey) com.ilyskyo.blancall.R.string.ai_api_key_hide
                                        else com.ilyskyo.blancall.R.string.ai_api_key_show
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                        shape = SmoothRoundedCornerShape(10.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_model_name)) },
                        supportingText = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_model_hint)) },
                        singleLine = true,
                        shape = SmoothRoundedCornerShape(10.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        stringResource(com.ilyskyo.blancall.R.string.ai_context_window),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            0 to stringResource(com.ilyskyo.blancall.R.string.ai_context_auto),
                            8_192 to "8K",
                            32_768 to "32K",
                            131_072 to "128K"
                        ).forEach { (value, label) ->
                            FilterChip(
                                selected = contextTokens == value,
                                onClick = { contextTokens = value },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(com.ilyskyo.blancall.R.string.ai_context_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                } else {
                    // ── 联网搜索配置 ──
                    Text(stringResource(com.ilyskyo.blancall.R.string.ai_provider), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = provider == "tavily",
                            onClick = { provider = "tavily" },
                            label = { Text("Tavily", style = MaterialTheme.typography.labelSmall) }
                        )
                        FilterChip(
                            selected = provider == "custom",
                            onClick = { provider = "custom" },
                            label = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_custom_provider), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (provider == "custom") {
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_search_url)) },
                            supportingText = {
                                Text(
                                    stringResource(urlProblem ?: com.ilyskyo.blancall.R.string.ai_search_url_hint),
                                    color = if (urlProblem != null) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            isError = urlProblem != null,
                            singleLine = true,
                            shape = SmoothRoundedCornerShape(10.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(com.ilyskyo.blancall.R.string.ai_auth_style), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = authStyle == "body",
                                onClick = { authStyle = "body" },
                                label = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_auth_body), style = MaterialTheme.typography.labelSmall) }
                            )
                            FilterChip(
                                selected = authStyle == "bearer",
                                onClick = { authStyle = "bearer" },
                                label = { Text(stringResource(com.ilyskyo.blancall.R.string.ai_auth_bearer), style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (isEditing) stringResource(com.ilyskyo.blancall.R.string.ai_api_key_keep) else stringResource(com.ilyskyo.blancall.R.string.ai_api_key)) },
                        supportingText = when {
                            provider == "custom" && AiClient.isLocalEndpoint(baseUrl) -> ({
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.ai_api_key_local_optional),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            })
                            provider == "tavily" && apiKey.isBlank() && !(isEditing && hasStoredKey) -> ({
                                Text(
                                    stringResource(com.ilyskyo.blancall.R.string.ai_api_key_required),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            })
                            else -> null
                        },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showKey = !showKey }) {
                                Text(
                                    stringResource(
                                        if (showKey) com.ilyskyo.blancall.R.string.ai_api_key_hide
                                        else com.ilyskyo.blancall.R.string.ai_api_key_show
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                        shape = SmoothRoundedCornerShape(10.dp)
                    )
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(com.ilyskyo.blancall.R.string.ai_key_security),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }

            // ── 测试连接（对话配置）：让「地址/模型/Key 哪里填错了」在保存前就暴露 ──
            if (isChat) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (testState != ConnectionTestState.Testing) {
                                testState = ConnectionTestState.Testing
                                scope.launch {
                                    val key = if (apiKey.isNotBlank()) apiKey
                                    else withContext(Dispatchers.IO) { existingChat?.decryptApiKey().orEmpty() }
                                    if (key.isBlank() && !AiClient.isLocalEndpoint(baseUrl)) {
                                        testState = ConnectionTestState.Failed(
                                            context.getString(com.ilyskyo.blancall.R.string.ai_error_no_key)
                                        )
                                        return@launch
                                    }
                                    // 真发一次最小规模的对话请求：只有「地址 + Key + 模型名」这一整条链路
                                    // 都能走通才算连通（判定细节见 AiClient.probe）
                                    testState = try {
                                        val result = withTimeoutOrNull(30_000) {
                                            AiClient.probe(
                                                baseUrl = baseUrl.trim(),
                                                apiKey = key,
                                                model = model.trim(),
                                                readTimeoutMs = 25_000
                                            )
                                        }
                                        if (result == null) {
                                            ConnectionTestState.Failed(
                                                context.getString(com.ilyskyo.blancall.R.string.ai_error_timeout)
                                            )
                                        } else {
                                            ConnectionTestState.Success(result.latencyMs)
                                        }
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: AiClient.AiException) {
                                        ConnectionTestState.Failed(e.messageFor(context))
                                    } catch (e: Exception) {
                                        ConnectionTestState.Failed(
                                            e.message
                                                ?: context.getString(com.ilyskyo.blancall.R.string.ai_error_request_failed)
                                        )
                                    }
                                }
                            }
                        },
                        enabled = canTest && testState != ConnectionTestState.Testing,
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = SmoothRoundedCornerShape(12.dp)
                    ) {
                        if (testState == ConnectionTestState.Testing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(com.ilyskyo.blancall.R.string.ai_testing),
                                style = MaterialTheme.typography.labelMedium
                            )
                        } else {
                            Text(
                                stringResource(com.ilyskyo.blancall.R.string.ai_test_connection),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    when (val st = testState) {
                        is ConnectionTestState.Success -> {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(
                                    com.ilyskyo.blancall.R.string.ai_test_success_detail,
                                    formatLatency(st.latencyMs)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        is ConnectionTestState.Failed -> {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(com.ilyskyo.blancall.R.string.ai_test_failed, st.message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        else -> Unit
                    }
                }
            }

                // ── 保存 ──
            Button(
                onClick = {
                    if (saving) return@Button
                    saving = true
                    saveError = false
                    // Keystore 加解密放 IO 线程
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            when {
                                isChat && isEditing -> profileId?.let {
                                    AiConfigStore.updateChatProfile(it, name, baseUrl, apiKey, model, contextTokens)
                                } ?: false
                                isChat -> AiConfigStore.addChatProfile(name, baseUrl, apiKey, model, contextTokens) != null
                                isEditing -> profileId?.let {
                                    AiConfigStore.updateSearchProfile(it, name, provider, baseUrl, authStyle, apiKey)
                                } ?: false
                                else -> AiConfigStore.addSearchProfile(name, provider, baseUrl, authStyle, apiKey) != null
                            }
                        }
                        if (ok) {
                            navController.popBackStack()
                        } else {
                            // 加密保存失败（密钥库不可用等）：留在当前页提示，绝不静默丢失配置
                            saving = false
                            saveError = true
                        }
                    }
                },
                enabled = canSave && !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .height(48.dp),
                shape = SmoothRoundedCornerShape(12.dp)
            ) {
                Text(if (isEditing) stringResource(com.ilyskyo.blancall.R.string.ai_save_changes) else stringResource(com.ilyskyo.blancall.R.string.ai_create_profile))
            }

            if (saveError) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(com.ilyskyo.blancall.R.string.ai_key_encrypt_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }
    }
}
