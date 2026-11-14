// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.data.ai

import android.content.Context
import com.ilyskyo.blancall.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

/**
 * 联网搜索客户端：把一条查询变成「可直接投喂 LLM 的若干条摘要」。
 *
 * 支持三种来源：
 * - `tavily`（默认）：Tavily 官方端点，协议固定；
 * - `deepseek`：DeepSeek 于 2026-10-17 开放的官方搜索接口 `/v1/tools/search`，
 *   与对话接口共用同一个 Key 与 base URL，按成功请求计费（5 元 / 1000 次）；
 * - `custom`：用户自填的 Tavily 兼容端点。
 *
 * 用途：AI 对话时的知识核验 —— 搜索 → 结果注入上下文 → AI 基于搜索 + 文章回答。
 */
object SearchClient {

    /** 单条搜索结果 */
    data class SearchResult(
        val title: String,
        val content: String,
        val url: String
    )

    /**
     * 可展示给用户的业务错误。网络层不持有 Context，错误只登记资源号与参数，
     * 由展示方调用 [messageFor] 按当前界面语言渲染。
     */
    class SearchException(
        message: String,
        val messageRes: Int? = null,
        val formatArgs: List<Any> = emptyList()
    ) : Exception(message) {
        fun messageFor(context: Context): String =
            messageRes?.let { context.getString(it, *formatArgs.toTypedArray()) } ?: message.orEmpty()
    }

    private const val TAVILY_ENDPOINT = "https://api.tavily.com/search"

    /**
     * DeepSeek 官方搜索端点。注意它与 chat/completions 是**两个独立接口**：
     * 对话请求里没有「联网」开关，要不要搜、搜完怎么拼进上下文，都得客户端自己做。
     */
    const val DEEPSEEK_SEARCH_ENDPOINT = "https://api.deepseek.com/v1/tools/search"

    /**
     * 执行搜索。必须在 IO 线程调用。
     *
     * 配置真正生效：provider=custom 且 baseUrl 非空 → 用用户自定义端点（原样使用，不拼路径）；
     * 否则回退到 Tavily 官方端点（默认行为与旧版完全一致）。
     * 认证方式：authStyle=bearer → Key 走 Authorization 头（body 不再带 api_key）；
     * 否则维持原样（JSON body 携带 api_key）。
     *
     * @param profile 当前生效的搜索配置（含 provider / baseUrl / authStyle / apiKeyEnc）
     * @param query  搜索关键词（自动截断防超长）
     * @param maxResults 返回条数上限
     */
    fun search(profile: AiSearchProfile, query: String, maxResults: Int = 5): List<SearchResult> {
        // 端点解析：自定义模式必须用用户填的完整 URL；provider=custom 却没填地址时**报错而非回退**
        // ——回退到 Tavily 会把用户的自定义 Key 发给第三方，这正是本次修复要消除的问题。
        val endpoint = when (profile.provider) {
            "custom" -> {
                val raw = profile.baseUrl.trim()
                if (raw.isEmpty()) throw SearchException("Empty URL", R.string.search_error_url_empty)
                if (!raw.startsWith("http://") && !raw.startsWith("https://")) {
                    throw SearchException("Invalid URL", R.string.search_error_url_invalid)
                }
                raw
            }
            // 端点由服务商决定，不读 baseUrl：用户把 baseUrl 改坏也不该影响这条链路
            "deepseek" -> DEEPSEEK_SEARCH_ENDPOINT
            else -> TAVILY_ENDPOINT
        }
        // 解密 Key 仍在此处完成：search 本身只在 IO 线程被调用（见文档注释），满足 decryptApiKey 的线程约束
        val apiKey = profile.decryptApiKey().ifBlank {
            // DeepSeek 的搜索与对话共用同一个 Key：搜索配置留空就复用当前对话配置，
            // 用户不必把同一串 Key 再抄一遍。其他服务商没有这种共用关系，保持留空即无鉴权。
            if (profile.provider == "deepseek") {
                AiConfigStore.activeChatProfile()?.decryptApiKey().orEmpty()
            } else ""
        }

        val conn = try {
            (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept-Encoding", "identity")
                // Bearer 认证：Key 放请求头；body 认证（默认）才在 JSON 里带 api_key。
                // 自定义服务可能完全不需要鉴权，空 Key 就不发任何认证字段。
                if (apiKey.isNotBlank() && (profile.authStyle == "bearer" || profile.provider == "deepseek")) {
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
                doOutput = true
            }
        } catch (e: Exception) {
            throw SearchException("Invalid URL: ${e.message}", R.string.search_error_url_invalid)
        }
        try {
            val body = JSONObject().apply {
                if (profile.provider == "deepseek") {
                    // DeepSeek 的字段名与 Tavily 不同：count 而不是 max_results，
                    // 也没有 search_depth。need_content=false：summary 已是给模型读的摘要，
                    // 取整页正文只会白烧上下文。
                    put("query", query.take(300))
                    put("count", maxResults)
                    put("need_content", false)
                } else {
                    // body 认证（默认）才把 api_key 放进 JSON；bearer 模式不放，改用请求头携带
                    if (profile.authStyle != "bearer" && apiKey.isNotBlank()) {
                        put("api_key", apiKey)
                    }
                    put("query", query.take(300))
                    put("max_results", maxResults)
                    put("search_depth", "basic")
                }
            }.toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code != 200) {
                try {
                    conn.errorStream?.use { it.readBytes().take(1024) }
                } catch (_: Exception) { }
                throw when (code) {
                    401, 403 -> SearchException("HTTP 401/403", R.string.search_error_auth)
                    429 -> SearchException("HTTP 429", R.string.search_error_quota)
                    else -> SearchException("HTTP $code", R.string.search_error_http, listOf(code))
                }
            }

            // 与 AI 请求同口径：服务端无视 identity 仍 gzip 时自行解压
            val encoding = conn.getHeaderField("Content-Encoding")
            val rawInput: InputStream = conn.inputStream
            val input: InputStream = if (encoding != null && encoding.contains("gzip", ignoreCase = true)) {
                GZIPInputStream(rawInput)
            } else {
                rawInput
            }
            val text = input.bufferedReader(Charset.forName("UTF-8")).use { it.readText() }
            val json = try {
                JSONObject(text)
            } catch (_: Exception) {
                throw SearchException("Invalid JSON", R.string.search_error_invalid_response)
            }
            val arr = json.optJSONArray("results") ?: JSONArray()
            return (0 until arr.length()).mapNotNull { i ->
                val r = arr.optJSONObject(i) ?: return@mapNotNull null
                SearchResult(
                    title = r.optString("title", ""),
                    content = if (profile.provider == "deepseek") {
                        // 三个字段按「最完整 → 最简」回退：need_content=false 时 content 为空，
                        // 真实内容在 summary；老结果或不同返回里可能只有 snippet。
                        listOf("content", "summary", "snippet")
                            .map { r.optString(it, "") }
                            .firstOrNull { it.isNotBlank() }
                            .orEmpty()
                    } else {
                        r.optString("content", "")
                    },
                    url = r.optString("url", "")
                )
            }
        } catch (e: SearchException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            throw SearchException("UnknownHost", R.string.search_error_unreachable)
        } catch (e: java.net.SocketTimeoutException) {
            throw SearchException("SocketTimeout", R.string.search_error_timeout)
        } catch (e: javax.net.ssl.SSLException) {
            throw SearchException("SSLException", R.string.search_error_network)
        } catch (e: java.io.IOException) {
            throw SearchException("IOException", R.string.search_error_network)
        } finally {
            conn.disconnect()
        }
    }
}
