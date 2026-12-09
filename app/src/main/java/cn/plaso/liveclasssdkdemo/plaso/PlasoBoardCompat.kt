package cn.plaso.liveclasssdkdemo.plaso

import android.util.Log
import cn.plaso.upime.UpimeBoard
import java.lang.reflect.InvocationTargetException

/** 兼容尚未升级 SDK AAR 时的反射调用；参数 fileType 为 {@link cn.plaso.upime.UpimeObject} 常量。 */
object PlasoBoardCompat {
    private const val TAG = "PlasoBoardCompat"

    fun insertPreParsedDocument(
        board: UpimeBoard,
        targetPath: String,
        name: String,
        fileType: Int,
    ): Boolean {
        return try {
            val m = board.javaClass.getMethod(
                "insertPreParsedDocument",
                String::class.java,
                String::class.java,
                Int::class.javaPrimitiveType,
            )
            val ret = m.invoke(board, targetPath, name, fileType) as? Boolean
            Log.i(TAG, "[PreParsedInsert] invoke returned $ret")
            ret == true
        } catch (e: InvocationTargetException) {
            Log.e(TAG, "[PreParsedInsert] invoke threw", e.targetException ?: e)
            false
        } catch (e: ReflectiveOperationException) {
            Log.e(TAG, "[PreParsedInsert] reflection failed (SDK AAR may be old)", e)
            false
        }
    }
}
