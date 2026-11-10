// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.data.ai

import android.content.Context
import com.ilyskyo.blancall.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

/**
 * AI 对话客户端：调用 OpenAI 兼容的 chat/completions 接口（SSE 流式返回）。
 *
 * 兼容服务：OpenAI / DeepSeek / 通义千问 / 智谱 GLM / Kimi 等（只要支持 OpenAI 格式）。
 *
 * 安全约定：
 * - API Key 仅通过 Authorization: Bearer 头传递，不写入日志
 * - 使用系统默认 TLS 证书校验，不绕过 HTTPS 检查
 * - 错误信息分类返回，不携带敏感信息
 */
object AiClient {

    /** 对话消息（OpenAI 格式） */
    data class ChatMessage(val role: String, val content: String)

    /**
     * 可展示给用户的业务错误。
     *
     * 网络层拿不到界面语言，所以内部错误只登记资源号与参数，由展示方调用 [messageFor]
     * 按当前语言渲染；调用方已自行本地化时直接传 [message] 即可。
     */
    class AiException(
        message: String,
        val messageRes: Int? = null,
        val formatArgs: List<Any> = emptyList()
    ) : Exception(message) {
        fun messageFor(context: Context): String =
            messageRes?.let { context.getString(it, *formatArgs.toTypedArray()) } ?: message.orEmpty()
    }

    /**
     * 是否本机/模拟器端点。用于两件事：
     * 1. 这类端点常是 Ollama / LM Studio，允许不填 API Key；
     * 2. 网络安全配置只为它们放行 http 明文。
     */
    fun isLocalEndpoint(baseUrl: String): Boolean {
        val host = runCatching { URI(baseUrl.trim()).host }.getOrNull()
            ?.lowercase()
            ?.removeSurrounding("[", "]")
            ?: return false
        return host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "10.0.2.2"
    }

    /**
     * 兼容两种填写习惯：根地址（…/v1）与完整端点（…/v1/chat/completions）。
     * 后者若再拼一次 /chat/completions 会得到 404，这是配置里最常见的一类「模型名没问题却请求失败」。
     */
    fun chatEndpoint(baseUrl: String): String {
        val base = baseUrl.trim().trimEnd('/')
        return if (base.endsWith("/chat/completions", ignoreCase = true)) base
        else "$base/chat/completions"
    }

    /**
     * 流式对话：逐段返回 AI 增量内容。
     *
     * @param baseUrl API 地址（如 https://api.openai.com/v1，可自定义兼容服务）
     * @param apiKey  API Key
     * @param model   模型名
     * @param messages 对话历史（首条通常为 system 提示词）
     * @param onReasoning 思考型模型（DeepSeek-R1 一类）的 reasoning_content 增量长度回调。
     *   思考阶段正文一个字都不吐，调用方如果只看正文长度，会把「正在思考」误判成「连接卡死」。
     *   这里只上报长度当心跳，内容绝不进正文流（否则会把思考过程当成挖空结果解析）。
     * @return 增量文本流（每项为一段新内容）；网络/鉴权错误以 AiException 抛出
     */
    fun streamChat(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<ChatMessage>,
        onReasoning: ((Int) -> Unit)? = null
    ): Flow<String> = flow {
        val conn = try {
            (URL(chatEndpoint(baseUrl)).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 120_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "text/event-stream")
                // 明确要求不压缩：部分网关会强制 gzip，不解压会读到乱码（null/null 片段）
                setRequestProperty("Accept-Encoding", "identity")
                // 每次都用新连接：HttpURLConnection 会把上一条连接留在 keep-alive 池里复用，
                // 而 POST 不是幂等请求、底层不会自动重试。网关/代理提前关掉空闲连接后，
                // 下一个请求就被写进一条死 socket —— 表现是"发出去了但一个字节也不回来"，
                // 一直等到读超时。挖空请求每篇只发一两次，放弃复用的代价远小于这个坑。
                setRequestProperty("Connection", "close")
                // 本机模型可以完全无鉴权：空的 "Bearer " 反而会被部分网关判为非法凭据
                if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
                doOutput = true
            }
        } catch (e: Exception) {
            throw AiException("Invalid URL: ${e.message}", R.string.ai_endpoint_invalid)
        }
        try {
            val body = JSONObject().apply {
                put("model", model)
                put("stream", true)
                put("messages", JSONArray().apply {
                    messages.forEach { m -> put(JSONObject().put("role", m.role).put("content", m.content)) }
                })
            }.toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code != 200) {
                throw httpError(code, readErrorDetail(runCatching { conn.errorStream }.getOrNull()))
            }

            // 读取响应流：若服务端仍返回 gzip（无视 identity），检测后自动解压
            val encoding = conn.getHeaderField("Content-Encoding")
            val rawInput: InputStream = conn.inputStream
            val input: InputStream = if (encoding != null && encoding.contains("gzip", ignoreCase = true)) {
                GZIPInputStream(rawInput)
            } else {
                rawInput
            }

            // 逐行解析 SSE：data: {...}，结束标记 data: [DONE]
            val reader = input.bufferedReader(Charset.forName("UTF-8"))
            // 兼容部分中转服务：忽略 stream 参数直接返回完整 JSON（非 SSE），
            // 此时没有 data: 行，把非 data: 内容暂存，结束时若未收任何增量再整体解析
            val verboseBuffer = StringBuilder()
            var emittedAny = false
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) { verboseBuffer.append('\n'); continue }
                if (line.startsWith("data:")) {
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    try {
                        // 注意：optString(name) 在字段缺失时返回字符串 "null"，
                        // 而流式首条 delta 通常只有 role 无 content，必须用 has() 校验过滤
                        val deltaObj = JSONObject(data)
                            .optJSONArray("choices")?.optJSONObject(0)
                            ?.optJSONObject("delta")
                        val delta = if (deltaObj != null && deltaObj.has("content")) {
                            deltaObj.optString("content")
                        } else {
                            null
                        }
                        // 双重过滤：字段缺失（null）以及部分中转 API 发出的字面 "null" 字符串
                        if (!delta.isNullOrEmpty() && delta != "null") {
                            emittedAny = true
                            emit(delta)
                        } else {
                            // 思考型模型：思考阶段只有 reasoning_content，没有 content。
                            // 只把长度当活着的信号上报，不进正文
                            val thinking = if (deltaObj != null && deltaObj.has("reasoning_content")) {
                                deltaObj.optString("reasoning_content")
                            } else null
                            if (!thinking.isNullOrEmpty() && thinking != "null") {
                                onReasoning?.invoke(thinking.length)
                            }
                        }
                    } catch (_: Exception) {
                        // 跳过无法解析的片段（保持流式稳定性）
                    }
                } else {
                    // 非 SSE 行（完整 JSON / 中间有空白），先暂存用于兜底解析
                    verboseBuffer.append(line).append('\n')
                }
            }
            // 非 SSE 兜底：整段响应为完整 JSON 时提取 message.content 一次性返回
            val raw = verboseBuffer.toString().trim()
            if (raw.isNotEmpty() && raw.startsWith("{") && raw.endsWith("}")) {
                try {
                    val content = JSONObject(raw)
                        .optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("message")?.optString("content")
                    if (!content.isNullOrEmpty() && content != "null") {
                        emittedAny = true
                        emit(content)
                    }
                } catch (_: Exception) {
                    // 非标准 JSON/已按 SSE 处理过：忽略
                }
            }
            // 200 但没有任何正文（被内容过滤 / 余额耗尽却回空流等）：
            // 必须报错，否则界面会留下一个永远为空的助手气泡
            if (!emittedAny) throw AiException("Empty content", R.string.ai_error_empty)
        } catch (e: AiException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            throw AiException("UnknownHost", R.string.ai_error_unknown_host)
        } catch (e: java.net.SocketTimeoutException) {
            throw AiException("SocketTimeout", R.string.ai_error_timeout)
        } catch (e: java.net.ConnectException) {
            throw AiException("ConnectException", R.string.ai_error_connect)
        } catch (e: javax.net.ssl.SSLException) {
            throw AiException("SSLException", R.string.ai_error_ssl)
        } catch (e: java.io.IOException) {
            // 连接中途重置等：提示具体原因便于排查（内容不涉密）
            throw AiException(
                "IOException: ${e.message}",
                R.string.ai_error_io,
                listOf(e.message?.take(60) ?: "?")
            )
        } finally {
            conn.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    /**
     * 非流式对话：一次请求返回完整内容。
     *
     * 现在只有「测试连接」用这条路径（真正的对话一律走 [streamChat]），
     * 因此对外暴露的是 [probe]：它按「请求是否被受理」而不是「正文是否非空」判定成功。
     *
     * @param baseUrl API 地址
     * @param apiKey  API Key
     * @param model   模型名
     * @param messages 对话历史（首条通常为 system 提示词）
     * @return 原始应答正文；网络/鉴权/空应答错误以 [AiException] 抛出
     */
    private fun postChatRaw(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<ChatMessage>,
        /** 仅用于「测试连接」这类短请求：限制输出，避免为了验证连通性生成一大段内容 */
        maxTokens: Int? = null,
        /** 调用方可收紧读超时（测试连接等），默认与流式请求一致 */
        readTimeoutMs: Int = 120_000
    ): String {
        val conn = try {
            (URL(chatEndpoint(baseUrl)).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = readTimeoutMs
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "close")
                if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
                doOutput = true
            }
        } catch (e: Exception) {
            throw AiException("Invalid URL: ${e.message}", R.string.ai_endpoint_invalid)
        }
        try {
            val body = JSONObject().apply {
                put("model", model)
                put("stream", false)
                if (maxTokens != null) put("max_tokens", maxTokens)
                put("messages", JSONArray().apply {
                    messages.forEach { m -> put(JSONObject().put("role", m.role).put("content", m.content)) }
                })
            }.toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code != 200) {
                throw httpError(code, readErrorDetail(runCatching { conn.errorStream }.getOrNull()))
            }

            val encoding = conn.getHeaderField("Content-Encoding")
            val rawInput: InputStream = conn.inputStream
            val input: InputStream = if (encoding != null && encoding.contains("gzip", ignoreCase = true)) {
                GZIPInputStream(rawInput)
            } else {
                rawInput
            }
            return input.bufferedReader(Charset.forName("UTF-8")).use { it.readText() }
        } catch (e: AiException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            throw AiException("UnknownHost", R.string.ai_error_unknown_host)
        } catch (e: java.net.SocketTimeoutException) {
            throw AiException("SocketTimeout", R.string.ai_error_timeout)
        } catch (e: java.net.ConnectException) {
            throw AiException("ConnectException", R.string.ai_error_connect)
        } catch (e: javax.net.ssl.SSLException) {
            throw AiException("SSLException", R.string.ai_error_ssl)
        } catch (e: java.io.IOException) {
            throw AiException(
                "IOException: ${e.message}",
                R.string.ai_error_io,
                listOf(e.message?.take(60) ?: "?")
            )
        } finally {
            conn.disconnect()
        }
    }

    /** 「测试连接」结果 */
    data class ProbeResult(
        /** 从发请求到收到完整应答的耗时（毫秒） */
        val latencyMs: Long,
        /** 是否真的拿到了正文（思考型模型可能把预算全花在 reasoning 上，正文为空但仍算连通） */
        val hasText: Boolean,
        val finishReason: String?
    )

    /**
     * 测试连接：真发一次最小规模的非流式对话，判定「这个地址 + Key + 模型名」能不能用。
     *
     * 与旧实现的区别（旧版把「正文非空」当唯一成功条件，导致思考型模型在
     * max_tokens=8 时把预算全用在 reasoning 上、正文为空 → 明明能对话却报「AI 未返回有效内容」）：
     * - 200 且能解析出 choices 就算连通，不看正文是否为空；
     * - 接受 reasoning_content / finish_reason 作为「请求被受理」的证据；
     * - 服务端不接受 max_tokens 时（400 且提到该参数）自动去掉再试一次。
     *
     * @throws AiException 网络/鉴权/参数/空应答等失败原因
     */
    suspend fun probe(
        baseUrl: String,
        apiKey: String,
        model: String,
        readTimeoutMs: Int = 25_000
    ): ProbeResult = withContext(Dispatchers.IO) {
        val startedAt = System.nanoTime()
        val messages = listOf(ChatMessage("user", "ping"))
        val raw = try {
            postChatRaw(baseUrl, apiKey, model, messages, PROBE_MAX_TOKENS, readTimeoutMs)
        } catch (e: AiException) {
            val detail = e.message.orEmpty()
            if (detail.contains("max_tokens", ignoreCase = true) ||
                detail.contains("max_completion_tokens", ignoreCase = true)
            ) {
                postChatRaw(baseUrl, apiKey, model, messages, maxTokens = null, readTimeoutMs = readTimeoutMs)
            } else {
                throw e
            }
        }
        val latency = (System.nanoTime() - startedAt) / 1_000_000
        when (val verdict = probeVerdict(raw)) {
            is ProbeVerdict.Ok -> ProbeResult(latency, verdict.hasText, verdict.finishReason)
            is ProbeVerdict.ServerError -> throw AiException(
                "Server error: ${verdict.message}",
                R.string.ai_error_bad_request_detail,
                listOf(verdict.message)
            )
            ProbeVerdict.NoChoices, ProbeVerdict.EmptyBody, ProbeVerdict.Unparsable ->
                throw AiException("Invalid response", R.string.ai_error_empty)
        }
    }

    /** 探测请求的 max_tokens：够思考型模型把 reasoning 起个头、又不至于真生成一大段 */
    private const val PROBE_MAX_TOKENS = 64

    /**
     * 把一条非流式应答判定为「连通 / 服务端报错 / 无效应答」。
     * 抽成纯函数是为了能单测：这里每一支都对应过真实的兼容服务差异。
     */
    internal fun probeVerdict(body: String): ProbeVerdict {
        if (body.isBlank()) return ProbeVerdict.EmptyBody
        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            return ProbeVerdict.Unparsable
        }
        // 少数中转会在 200 里塞 error 对象：这不是连通成功，要把真实原因带出去
        json.optJSONObject("error")?.let { err ->
            val msg = err.optString("message", "").ifBlank { err.toString() }
            return ProbeVerdict.ServerError(msg.take(160))
        }
        val choices = json.optJSONArray("choices")
        if (choices == null || choices.length() == 0) return ProbeVerdict.NoChoices
        val first = choices.optJSONObject(0)
        val message = first?.optJSONObject("message")
        // optString 在字段缺失时返回 "null" 字符串，必须显式剔除
        val content = message?.optString("content", "").orEmpty()
        val reasoning = message?.optString("reasoning_content", "").orEmpty()
        val finish = first?.optString("finish_reason", "").orEmpty()
        val hasText = (content.isNotBlank() && content != "null") ||
            (reasoning.isNotBlank() && reasoning != "null")
        return ProbeVerdict.Ok(hasText, finish.takeIf { it.isNotBlank() && it != "null" })
    }

    /** 把 HTTP 状态码与可选的服务器说明变成用户能照着修的提示 */
    private fun httpError(code: Int, detail: String): AiException = when (code) {
        401, 403 -> AiException("HTTP 401/403", R.string.ai_error_auth)
        429 -> AiException("HTTP 429", R.string.ai_error_rate_limit)
        400 -> if (detail.isBlank()) {
            AiException("HTTP 400", R.string.ai_error_bad_request)
        } else {
            AiException("HTTP 400: $detail", R.string.ai_error_bad_request_detail, listOf(detail))
        }
        else -> if (detail.isBlank()) {
            AiException("HTTP $code", R.string.ai_error_http, listOf(code))
        } else {
            AiException("HTTP $code: $detail", R.string.ai_error_http_detail, listOf(code, detail))
        }
    }

    /** 只读前 [limit] 个字符：错误体可能很大，绝不整段读进内存再截断 */
    private fun readTextLimited(input: InputStream?, limit: Int): String {
        if (input == null) return ""
        return input.use {
            val reader = it.bufferedReader(Charset.forName("UTF-8"))
            val buf = CharArray(limit)
            var total = 0
            while (total < limit) {
                val n = reader.read(buf, total, limit - total)
                if (n < 0) break
                total += n
            }
            String(buf, 0, total)
        }
    }

    /**
     * 提取服务端错误说明（OpenAI 风格的 error.message / message / detail）。
     * 拿不到就退回原文；HTML 错误页没有可读信息，直接丢弃。
     */
    private fun readErrorDetail(stream: InputStream?): String {
        val raw = readTextLimited(stream, 2048).trim()
        if (raw.isEmpty() || raw.startsWith("<")) return ""
        val parsed = try {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message", "").orEmpty()
                .ifBlank { obj.optString("message", "") }
                .ifBlank { obj.optString("detail", "") }
        } catch (_: Exception) {
            ""
        }
        return parsed.ifBlank { raw }
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(160)
    }
}

/** 「测试连接」的应答判定结果 */
internal sealed interface ProbeVerdict {
    /** 请求被服务端受理（正文可能为空，例如思考型模型把预算全用在 reasoning 上） */
    data class Ok(val hasText: Boolean, val finishReason: String?) : ProbeVerdict

    /** 200 但报文里带 error 对象（中转常见） */
    data class ServerError(val message: String) : ProbeVerdict

    /** 200 但没有任何 choices：被内容过滤、余额耗尽却回空壳等 */
    data object NoChoices : ProbeVerdict

    data object EmptyBody : ProbeVerdict

    /** 不是 JSON：多半打到了网页/代理提示页 */
    data object Unparsable : ProbeVerdict
}
