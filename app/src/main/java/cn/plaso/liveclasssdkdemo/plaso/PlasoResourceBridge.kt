package cn.plaso.liveclasssdkdemo.plaso

import android.util.Log
import cn.plaso.liveclasssdkdemo.preload.PreloadListSupport
import cn.plaso.upime.IResourceProvider
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/** 在含 getPreloadFiles 的新版 SDK 上挂载 Plaso 通道预加载；旧 AAR 无此方法时跳过。 */
object PlasoResourceBridge {
    private const val TAG = "PlasoResourceBridge"

    fun attachPreloadIfSupported(base: IResourceProvider): IResourceProvider {
        val preloadCallbackClass = runCatching {
            Class.forName("cn.plaso.upime.IPreloadListCallback")
        }.getOrNull() ?: return base
        val method = base.javaClass.methods.firstOrNull {
            it.name == "getPreloadFiles" && it.parameterTypes.size == 1
        } ?: return base
        return Proxy.newProxyInstance(
            base.javaClass.classLoader,
            arrayOf(IResourceProvider::class.java),
            PreloadInvocationHandler(base, method, preloadCallbackClass),
        ) as IResourceProvider
    }

    private class PreloadInvocationHandler(
        private val base: IResourceProvider,
        private val preloadMethod: Method,
        private val preloadCallbackClass: Class<*>,
    ) : InvocationHandler {
        override fun invoke(proxy: Any?, method: Method, args: Array<out Any>?): Any? {
            if (method.name == "getPreloadFiles" && args?.size == 1) {
                val callback = args[0]
                if (!(PlasoIntegrationStore.sessionActive && PlasoIntegrationStore.enableFilePreload)) {
                    Log.d(TAG, "getPreloadFiles -> null (preload off)")
                    invokeOnPreloadFiles(callback, null)
                    return null
                }
                val raw = PlasoIntegrationStore.preloadListJson.trim()
                if (raw.isEmpty()) {
                    Log.d(TAG, "getPreloadFiles -> null (empty JSON)")
                    invokeOnPreloadFiles(callback, null)
                    return null
                }
                val parsed = PreloadListSupport.parseManualListJson(raw)
                if (parsed == null) {
                    Log.w(TAG, "getPreloadFiles parse failed raw=$raw")
                    invokeOnPreloadFiles(callback, null)
                    return null
                }
                val list = PreloadListSupport.normalizeForSdk(parsed)
                Log.d(TAG, "getPreloadFiles -> ${list.size}")
                invokeOnPreloadFiles(callback, if (list.isEmpty()) null else list)
                return null
            }
            return method.invoke(base, *(args ?: emptyArray()))
        }

        private fun invokeOnPreloadFiles(callback: Any, list: List<List<Any>>?) {
            val m = callback.javaClass.methods.firstOrNull { it.name == "onPreloadFiles" } ?: return
            m.invoke(callback, list)
        }
    }
}