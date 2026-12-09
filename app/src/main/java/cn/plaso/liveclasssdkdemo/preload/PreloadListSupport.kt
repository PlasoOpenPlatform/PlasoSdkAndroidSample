package cn.plaso.liveclasssdkdemo.preload

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import okhttp3.OkHttpClient

/** 预加载清单一项：展示名 + targetPath + 文件类别 type（21 PPT / 100 PDF / 110 Word / 120 Excel，与资料中心同一套） */
data class PreloadPickItem(
    val title: String,
    val targetPath: String,
    val layerType: Int,
)

object PreloadListSupport {
    private val gson = Gson()

    fun formatListForEditor(items: List<List<Any>>): String = gson.toJson(items)

    /** 解析手动输入；空串视为未配置 */
    fun parseManualListJson(raw: String): List<List<Any>>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val type = object : TypeToken<List<List<Any>>>() {}.type
            gson.fromJson<List<List<Any>>>(trimmed, type)
        } catch (_: Exception) {
            null
        }
    }

    fun buildEntriesFromPickItems(selected: List<PreloadPickItem>): List<List<Any>> {
        return selected.map { item ->
            listOf(item.targetPath, item.title, item.layerType)
        }
    }

    /** 交给 Flutter / MethodChannel 前规范 type 为 Int */
    fun normalizeForSdk(raw: List<List<Any>>): List<List<Any>> {
        return raw.mapNotNull { row ->
            if (row.size < 3) return@mapNotNull null
            val typeNum = when (val t = row[2]) {
                is Number -> t.toInt()
                is String -> t.toIntOrNull()
                else -> null
            } ?: return@mapNotNull null
            listOf(row[0].toString(), row[1].toString(), typeNum)
        }
    }

    fun fetchPreloadPickItems(
        client: OkHttpClient,
        meetingId: String?,
        onSuccess: (List<PreloadPickItem>) -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        PlasoPreparseClient.fetchPreloadPickItems(
            client,
            meetingId,
            onSuccess,
            onFailure,
        )
    }

    /**
     * 后缀 → 文件类别（宿主只需说明是什么文件，不必关心连续滚动/图片模式；
     * 最终层类型 1000/1010/1100/1110/1200/210 由 SDK 按课堂配置转换）。
     */
    fun mapExtToPreloadFileType(ext: String): Int? {
        return when (ext) {
            "ppt", "pptx" -> 21
            "pdf" -> 100
            "doc", "docx" -> 110
            "xls", "xlsx" -> 120
            else -> null
        }
    }
}