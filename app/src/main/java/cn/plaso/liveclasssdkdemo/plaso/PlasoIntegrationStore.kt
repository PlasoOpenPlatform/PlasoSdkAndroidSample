package cn.plaso.liveclasssdkdemo.plaso

/**
 * 进课时写入：预加载开关 + EditText 清单 JSON（手写或资料中心回填，与是否进过资料中心无关）。
 * sessionActive 表示当前在 Plaso 预加载课堂会话（课内 Plaso API / 资料中心）。
 */
object PlasoIntegrationStore {
    @Volatile
    var sessionActive: Boolean = false

    var meetingIdForSession: String = ""
    var enableFilePreload: Boolean = false
    var preloadListJson: String = ""

    fun beginLiveSession(meetingId: String, enablePreload: Boolean, preloadJson: String) {
        meetingIdForSession = meetingId
        enableFilePreload = enablePreload
        preloadListJson = preloadJson
        sessionActive = true
    }

    fun endLiveSession() {
        sessionActive = false
    }
}