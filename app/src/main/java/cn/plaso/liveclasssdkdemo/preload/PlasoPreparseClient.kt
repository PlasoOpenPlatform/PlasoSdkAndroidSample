package cn.plaso.liveclasssdkdemo.preload

import android.content.Context
import android.net.Uri
import android.util.Log
import cn.plaso.liveclasssdkdemo.Config
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 预解析文件记录（列表 / meeting 查询共用） */
data class PlasoFileRecord(
    val id: String,
    val title: String,
    val targetPath: String,
    val status: String,
    val convertPages: Int,
    val url: String,
)

/** 上传接口返回 */
data class PlasoUploadResult(
    val fileId: String,
    val taskId: String,
    val status: String,
)

object PlasoPreparseClient {
    private const val TAG = "PlasoPreparseClient"

    private val baseHttpUrl: HttpUrl = PlasoPreparseConfig.BASE_URL.toHttpUrl()

    private fun apiPath(vararg segments: String): HttpUrl.Builder {
        var builder = baseHttpUrl.newBuilder()
        segments.forEach { builder = builder.addPathSegment(it) }
        return builder
    }

    /** 「环境设置」里选中的 AppId；Plaso 通道所有请求必须携带，服务端按它隔离文件（dev / test 各自独立） */
    private fun currentAppId(): String = Config.appId

    fun fetchPlasoFileList(
        client: OkHttpClient,
        status: String = "completed",
        limit: Int = 10_000,
        offset: Int = 0,
        onSuccess: (List<PlasoFileRecord>) -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        val url = apiPath("api", "plaso", "files", "list")
            .addQueryParameter("appId", currentAppId())
            .addQueryParameter("status", status)
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("offset", offset.toString())
            .build()
        getJson(client, url, onSuccess = { body ->
            onSuccess(parseFilesArray(body))
        }, onFailure = onFailure)
    }

    /** 课堂场景优先：当前 meeting 绑定的完整 file 对象 */
    fun fetchMeetingFiles(
        client: OkHttpClient,
        meetingId: String,
        onSuccess: (List<PlasoFileRecord>) -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        val url = apiPath("api", "meetings", meetingId, "files").build()
        getJson(client, url, onSuccess = { body ->
            val data = body.optJSONObject("data") ?: JSONObject()
            val files = data.optJSONArray("files") ?: return@getJson onSuccess(emptyList())
            val list = ArrayList<PlasoFileRecord>()
            for (i in 0 until files.length()) {
                parseFileObject(files.optJSONObject(i) ?: continue)?.let { list.add(it) }
            }
            onSuccess(list)
        }, onFailure = onFailure)
    }

    fun uploadPlasoFile(
        client: OkHttpClient,
        context: Context,
        contentUri: Uri,
        displayName: String,
        onSuccess: (PlasoUploadResult) -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        try {
            val cacheFile = copyUriToCache(context, contentUri, displayName)
            val mediaType = guessMediaType(displayName).toMediaTypeOrNull()
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("appId", currentAppId())
                .addFormDataPart(
                    "file",
                    displayName,
                    cacheFile.asRequestBody(mediaType)
                )
                .build()
            val url = apiPath("api", "plaso", "files", "upload").build()
            val request = Request.Builder().url(url).post(body).build()
            client.newCall(request).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    cacheFile.delete()
                    onFailure(e)
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    response.use { res ->
                        cacheFile.delete()
                        val raw = res.body?.string().orEmpty()
                        if (!res.isSuccessful) {
                            onFailure(IllegalStateException("upload HTTP ${res.code}: $raw"))
                            return
                        }
                        try {
                            val root = JSONObject(raw)
                            if (!root.optBoolean("success", false)) {
                                onFailure(IllegalStateException(root.optString("error", root.optString("message", "upload failed"))))
                                return
                            }
                            val data = root.optJSONObject("data")
                                ?: throw IllegalStateException("missing data")
                            val fileId = data.optString("fileId").ifBlank { data.optString("id") }
                            if (fileId.isBlank()) {
                                throw IllegalStateException("missing fileId")
                            }
                            onSuccess(
                                PlasoUploadResult(
                                    fileId = fileId,
                                    taskId = data.optString("taskId"),
                                    status = data.optString("status", "parsing"),
                                )
                            )
                        } catch (e: Exception) {
                            onFailure(e)
                        }
                    }
                }
            })
        } catch (e: Exception) {
            onFailure(e)
        }
    }

    fun bindMeetingFile(
        client: OkHttpClient,
        meetingId: String,
        fileId: String,
        onSuccess: () -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        val url = apiPath("api", "meetings", meetingId, "files").build()
        val json = JSONObject().put("fileId", fileId).toString()
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
        val request = Request.Builder().url(url).post(body).build()
        client.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = onFailure(e)
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use { res ->
                    val raw = res.body?.string().orEmpty()
                    // 返回体可能不是 JSON（网关页/空串）；解析异常必须走 onFailure，
                    // 否则回调链断掉，调用方的计数与按钮状态都无法恢复
                    val ok = res.isSuccessful && try {
                        JSONObject(raw).optBoolean("success", false)
                    } catch (_: Exception) {
                        false
                    }
                    if (!ok) {
                        onFailure(IllegalStateException("bind HTTP ${res.code}: $raw"))
                        return
                    }
                    onSuccess()
                }
            }
        })
    }

    fun buildParsedUrl(fileId: String, suffix: String): HttpUrl {
        return apiPath("api", "plaso", "files", fileId, "parsed-url")
            .addQueryParameter("appId", currentAppId())
            .addQueryParameter("suffix", suffix)
            .build()
    }

    fun fetchPreloadPickItems(
        client: OkHttpClient,
        meetingId: String?,
        onSuccess: (List<PreloadPickItem>) -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        val mapRecords: (List<PlasoFileRecord>) -> Unit = { records ->
            val items = records.mapNotNull { record ->
                toPreloadPickItem(record)
            }
            onSuccess(items)
        }
        if (!meetingId.isNullOrBlank()) {
            fetchMeetingFiles(
                client,
                meetingId,
                onSuccess = { meetingFiles ->
                    val completed = meetingFiles.filter {
                        it.status.equals("completed", ignoreCase = true)
                    }
                    if (completed.isNotEmpty()) {
                        mapRecords(completed)
                    } else {
                        fetchPlasoFileList(client, onSuccess = mapRecords, onFailure = onFailure)
                    }
                },
                onFailure = {
                    fetchPlasoFileList(client, onSuccess = mapRecords, onFailure = onFailure)
                },
            )
        } else {
            fetchPlasoFileList(client, onSuccess = mapRecords, onFailure = onFailure)
        }
    }

    fun toPreloadPickItem(record: PlasoFileRecord): PreloadPickItem? {
        if (!record.status.equals("completed", ignoreCase = true)) return null
        if (record.targetPath.isBlank()) return null
        val ext = fileExt(record.title, record.url)
        val fileType = PreloadListSupport.mapExtToPreloadFileType(ext)
            ?: return null
        return PreloadPickItem(record.title, record.targetPath.trim(), fileType)
    }

    private fun parseFilesArray(root: JSONObject): List<PlasoFileRecord> {
        val data = root.optJSONObject("data") ?: return emptyList()
        val files = data.optJSONArray("files") ?: return emptyList()
        val list = ArrayList<PlasoFileRecord>()
        for (i in 0 until files.length()) {
            parseFileObject(files.optJSONObject(i) ?: continue)?.let { list.add(it) }
        }
        return list
    }

    private fun parseFileObject(item: JSONObject): PlasoFileRecord? {
        val id = item.optString("id").ifBlank { item.optString("fileId") }
        if (id.isBlank()) return null
        val originalName = item.optString("originalName")
        val fileName = item.optString("fileName")
        val url = item.optString("url")
        val title = originalName.ifBlank { fileName.ifBlank { url.substringAfterLast('/') } }
        return PlasoFileRecord(
            id = id,
            title = title,
            targetPath = item.optString("targetPath", ""),
            status = item.optString("status", ""),
            convertPages = item.optInt("convertPages", 0),
            url = url,
        )
    }

    private fun getJson(
        client: OkHttpClient,
        url: HttpUrl,
        onSuccess: (JSONObject) -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        val request = Request.Builder()
            .url(url)
            .get()
            .addHeader("Accept", "application/json")
            .build()
        client.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = onFailure(e)
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use { res ->
                    val bodyStr = res.body?.string().orEmpty()
                    Log.i(TAG, "GET $url -> ${res.code}")
                    if (!res.isSuccessful) {
                        onFailure(IllegalStateException("HTTP ${res.code}: $bodyStr"))
                        return
                    }
                    try {
                        val root = JSONObject(bodyStr)
                        if (!root.optBoolean("success", true)) {
                            onFailure(IllegalStateException(root.optString("error", "success=false")))
                            return
                        }
                        onSuccess(root)
                    } catch (e: Exception) {
                        onFailure(e)
                    }
                }
            }
        })
    }

    private fun fileExt(title: String, url: String): String {
        val fromTitle = title.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (fromTitle.isNotEmpty()) return fromTitle
        return url.substringAfterLast('.', "").lowercase(Locale.ROOT)
    }

    private fun copyUriToCache(context: Context, uri: Uri, displayName: String): File {
        val safeName = displayName.replace(Regex("[\\\\/]"), "_")
        val out = File(context.cacheDir, "plaso_upload_$safeName")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(out).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("cannot open uri")
        return out
    }

    private fun guessMediaType(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "pdf" -> "application/pdf"
            "ppt", "pptx" -> "application/vnd.ms-powerpoint"
            "doc", "docx" -> "application/msword"
            "xls", "xlsx" -> "application/vnd.ms-excel"
            else -> "application/octet-stream"
        }
    }

    fun newHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}