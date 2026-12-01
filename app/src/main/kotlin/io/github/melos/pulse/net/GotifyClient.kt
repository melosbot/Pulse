package io.github.melos.pulse.net

import io.github.melos.pulse.model.ApplicationPayload
import io.github.melos.pulse.model.CurrentUser
import io.github.melos.pulse.model.GotifyApplication
import io.github.melos.pulse.model.GotifyInfo
import io.github.melos.pulse.model.GotifyJson
import io.github.melos.pulse.model.ServerHealth
import io.github.melos.pulse.model.ServerVersion
import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.model.MessagePayload
import io.github.melos.pulse.model.PagedMessages
import io.github.melos.pulse.notify.FocusLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

sealed class GotifyError(message: String) : Exception(message) {
    object Unauthorized : GotifyError("Token 无效（401）")

    /** [detail] 是服务端 `errorDescription` 原文，带上它才看得出 500 到底为什么 */
    data class Http(val code: Int, val detail: String = "") : GotifyError(
        if (detail.isBlank()) "HTTP $code" else "HTTP $code：$detail"
    )
    object InvalidResponse : GotifyError("响应格式错误")
    object InvalidUrl : GotifyError("服务器地址无效")
}

/**
 * Gotify REST API 封装。手写请求与 JSON 解析，不引入 Retrofit / OpenAPI 生成代码，
 * 保持依赖面最小。
 */
class GotifyClient(
    private val baseUrl: String,
    private val token: String,
    private val http: OkHttpClient = defaultClient
) {
    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    suspend fun currentUser(): CurrentUser = get("current/user")

    suspend fun applications(): List<GotifyApplication> = get("application")

    /**
     * 新建应用。带 [sortKey] 时服务端直接用它，跳过自己的「取最大键 +1」逻辑——
     * 那段逻辑遇到历史遗留的坏键会 500，客户端自己算键更稳（见 `data/SortKeys.kt`）。
     */
    suspend fun createApplication(
        name: String,
        description: String,
        defaultPriority: Int = 0,
        sortKey: String? = null
    ): GotifyApplication = send(
        "POST",
        "application",
        ApplicationPayload(
            name = name,
            description = description,
            defaultPriority = defaultPriority,
            sortKey = sortKey
        )
    )

    suspend fun updateApplication(
        id: Long,
        name: String,
        description: String,
        defaultPriority: Int = 0,
        sortKey: String? = null
    ): GotifyApplication = send(
        "PUT",
        "application/$id",
        ApplicationPayload(
            name = name,
            description = description,
            defaultPriority = defaultPriority,
            sortKey = sortKey
        )
    )

    /**
     * 上传应用头像。服务端接 multipart 的 `file` 字段，返回更新后的应用。
     * 图片本身不裁剪——官网前端也是原样上传，展示时由 UI 圆角裁切。
     */
    suspend fun uploadApplicationImage(id: Long, bytes: ByteArray, mime: String): GotifyApplication {
        val base = baseUrl.toHttpUrlOrNull() ?: throw GotifyError.InvalidUrl
        val url = base.newBuilder()
            .addPathSegment("application")
            .addPathSegment(id.toString())
            .addPathSegment("image")
            .build()
        // 文件名必须带扩展名：gotify 会按后缀校验（只认 .png/.jpg/.jpeg），缺后缀直接 400。
        // 后缀从 MIME 推，图片本身不做任何处理（不缩放、不转码）
        val fileName = "avatar." + when {
            mime.contains("jpeg", true) -> "jpg"
            mime.contains("jpg", true) -> "jpg"
            mime.contains("png", true) -> "png"
            mime.contains("gif", true) -> "gif"
            mime.contains("webp", true) -> "webp"
            mime.contains("heic", true) || mime.contains("heif", true) -> "heic"
            else -> "png"
        }
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, bytes.toRequestBody(mime.toMediaTypeOrNull()))
            .build()
        val request = Request.Builder()
            .url(url)
            .header("X-Gotify-Key", token)
            .post(body)
            .build()
        FocusLog.trace("net", "POST application/$id/image ${bytes.size}B")
        val bodyText = withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                FocusLog.trace("net", "POST application/$id/image -> ${response.code}")
                when {
                    response.code == 401 || response.code == 403 -> throw GotifyError.Unauthorized
                    !response.isSuccessful -> {
                        // 把服务端原文带出来：404 多半是应用已被删掉，400 才是图片格式问题
                        val error = errorFor(response)
                        FocusLog.trace("net", "上传头像失败 ${response.code} ${error.message}")
                        throw error
                    }
                    else -> response.body?.string() ?: throw GotifyError.InvalidResponse
                }
            }
        }
        return try {
            GotifyJson.decodeFromString<GotifyApplication>(bodyText)
        } catch (_: Exception) {
            throw GotifyError.InvalidResponse
        }
    }


    suspend fun messages(limit: Int = 100, since: Long? = null): PagedMessages =
        get("message") { builder ->
            builder.addQueryParameter("limit", limit.toString())
            since?.let { builder.addQueryParameter("since", it.toString()) }
        }

    /** 按应用分页读取消息（GET /application/{id}/message），since 向更旧方向翻页。 */
    suspend fun applicationMessages(
        appId: Long,
        limit: Int = 100,
        since: Long? = null
    ): PagedMessages = get("application/$appId/message") { builder ->
        builder.addQueryParameter("limit", limit.toString())
        since?.let { builder.addQueryParameter("since", it.toString()) }
    }

    /**
     * 重连补拉：Gotify 的 since 语义是「返回 id 小于 since 的消息」（往旧翻页），
     * 所以从最新页往回翻，直到覆盖已知的 afterID 或翻满 maxPages 页。
     * Gotify 的 since 语义容易搞反，不要"优化"。
     */
    suspend fun messagesNewer(afterID: Long, maxPages: Int = 3): List<GotifyMessage> {
        val collected = mutableListOf<GotifyMessage>()
        var since: Long? = null
        for (page in 0 until maxPages) {
            val result = messages(limit = 100, since = since)
            collected.addAll(result.messages)
            // 已经翻到已知消息，无需再往旧翻
            if (result.messages.any { it.id <= afterID }) break
            val nextSince = result.paging.since
            if (nextSince == null || result.messages.size < result.paging.limit) break
            since = nextSince
        }
        return collected.filter { it.id > afterID }
    }

    /**
     * 删除一条消息。404 说明别处已经删过，视为成功（幂等），
     * 这样本地缓存也能跟着清掉，不会出现删不掉的幽灵消息。
     */
    suspend fun deleteMessage(id: Long) = delete("message/$id")

    /** 清空全部消息（服务器侧），本地缓存由仓库跟着清 */
    suspend fun deleteAllMessages() = delete("message")

    /** 清空某个应用的全部消息 */
    suspend fun deleteApplicationMessages(id: Long) = delete("application/$id/message")

    /**
     * 发一条消息。用客户端 Token 时**必须**带 appid（否则 400）；
     * 用应用 Token 时 appid 可省略，这里统一都带上，两种情况都能用。
     */
    suspend fun postMessage(
        appId: Long?,
        title: String,
        message: String,
        priority: Int = 4
    ): GotifyMessage = send(
        "POST",
        "message",
        MessagePayload(appid = appId, title = title, message = message, priority = priority)
    )

    /** 服务端公开信息：版本 / 注册与登录方式 / 健康状态，都不需要鉴权 */
    suspend fun version(): ServerVersion = get("version")

    suspend fun gotifyInfo(): GotifyInfo = get("gotifyinfo")

    suspend fun health(): ServerHealth = get("health")

    /**
     * 通用 DELETE：404 视为已删除（幂等）。
     * [tolerateBadRequest] 用于「没有头像时服务端回 400」这类空操作。
     */
    private suspend fun delete(path: String, tolerateBadRequest: Boolean = false) {
        val base = baseUrl.toHttpUrlOrNull() ?: throw GotifyError.InvalidUrl
        val builder = base.newBuilder()
        path.split("/").filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        val request = Request.Builder()
            .url(builder.build())
            .header("X-Gotify-Key", token)
            .delete()
            .build()
        FocusLog.trace("net", "DELETE $path")
        withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                FocusLog.trace("net", "DELETE $path -> ${response.code}")
                when {
                    response.code == 401 || response.code == 403 -> throw GotifyError.Unauthorized
                    response.code == 404 -> Unit
                    response.code == 400 && tolerateBadRequest -> Unit
                    !response.isSuccessful -> throw errorFor(response)
                }
            }
        }
    }

    /** 应用图标地址（image 是相对路径，如 "static/defaultapp.png"） */
    fun imageUrl(app: GotifyApplication): String? {
        if (app.image.isBlank()) return null
        val base = baseUrl.toHttpUrlOrNull() ?: return null
        return base.resolve(app.image)?.toString()
    }

    private suspend inline fun <reified Req, reified T> send(
        method: String,
        path: String,
        payload: Req
    ): T {
        val base = baseUrl.toHttpUrlOrNull() ?: throw GotifyError.InvalidUrl
        val builder = base.newBuilder()
        path.split("/").filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }

        val body = GotifyJson.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(builder.build())
            .header("X-Gotify-Key", token)
            .method(method, body)
            .build()

        FocusLog.trace("net", "$method ${builder.build()} ")
        val bodyText = withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                FocusLog.trace("net", "$method $path -> ${response.code}")
                when {
                    response.code == 401 || response.code == 403 -> throw GotifyError.Unauthorized
                    !response.isSuccessful -> throw errorFor(response)
                    else -> response.body?.string() ?: throw GotifyError.InvalidResponse
                }
            }
        }
        return try {
            GotifyJson.decodeFromString<T>(bodyText)
        } catch (e: Exception) {
            FocusLog.trace("net", "$path 解析失败 ${e.message}")
            throw GotifyError.InvalidResponse
        }
    }

    private suspend inline fun <reified T> get(
        path: String,
        noinline query: ((HttpUrl.Builder) -> Unit)? = null
    ): T {
        val base = baseUrl.toHttpUrlOrNull() ?: throw GotifyError.InvalidUrl
        val builder = base.newBuilder()
        path.split("/").filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        query?.invoke(builder)

        val request = Request.Builder()
            .url(builder.build())
            .header("X-Gotify-Key", token)
            .get()
            .build()

        FocusLog.trace("net", "GET ${builder.build()}")
        val bodyText = withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                FocusLog.trace("net", "GET $path -> ${response.code}")
                when {
                    response.code == 401 || response.code == 403 -> throw GotifyError.Unauthorized
                    !response.isSuccessful -> throw errorFor(response)
                    else -> response.body?.string() ?: throw GotifyError.InvalidResponse
                }
            }
        }
        return try {
            GotifyJson.decodeFromString<T>(bodyText)
        } catch (e: Exception) {
            FocusLog.trace("net", "$path 解析失败 ${e.message}")
            throw GotifyError.InvalidResponse
        }
    }

    /** gotify 的错误体固定是 `{"error":…,"errorCode":…,"errorDescription":…}` */
    private fun errorFor(response: Response): GotifyError {
        val raw = runCatching { response.body?.string() }.getOrNull().orEmpty()
        val detail = runCatching {
            val obj = GotifyJson.parseToJsonElement(raw).jsonObject
            obj["errorDescription"]?.jsonPrimitive?.contentOrNull
                ?: obj["error"]?.jsonPrimitive?.contentOrNull
        }.getOrNull().orEmpty()
        FocusLog.trace("net", "${response.code} ${detail.ifBlank { "(无可读错误信息)" }}")
        return GotifyError.Http(response.code, detail)
    }
}
