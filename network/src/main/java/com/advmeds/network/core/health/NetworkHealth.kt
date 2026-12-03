package com.advmeds.network.core.health

/**
 * 持續監看用的網路狀態分項判斷與總判斷。
 *
 * 來源：照護站 mPHR_HealthStation_V2 的 NetworkHealthState.kt（efa20c07）。
 * 判斷規則不變；照護站的「SignalR」改為通用的「心跳來源」（heartbeat），
 * 由使用端提供，例如 SignalR、WebSocket 或定時 API。
 *
 * 時間參數一律使用單調時鐘（Android 用 SystemClock.elapsedRealtime()），不要用牆上時間。
 */

/** 系統網路（ConnectivityManager 是否有可用網路） */
enum class SystemNetworkCheck { CONNECTED, DISCONNECTED }

/** 心跳來源與真實 API 的結果 */
enum class CloudCheck {
    OK,
    FAIL,

    /** 尚無結果，或結果已超過保鮮時間 */
    UNKNOWN,
}

/** 總判斷結果。是否顯示、顯示什麼由使用端決定 */
enum class NetworkHealthState {
    /** 連得到公司 */
    NORMAL,

    /** 系統沒有可用網路（Wi-Fi 關閉、網路線拔除） */
    SYSTEM_OFFLINE,

    /** 公用網路待驗證（例如 iTaiwan 尚未按同意） */
    CAPTIVE_PORTAL,

    /** 系統有網路，但連不到公司（防火牆、對外線路、公司伺服器，一律需要報修） */
    CLOUD_UNREACHABLE,

    /** 資料不足（例如剛啟動） */
    UNKNOWN,
}

/** 目前使用中網路的類型 */
enum class NetworkTransport { WIFI, ETHERNET, OTHER, NONE }

/** 網路狀態圖示等級（照護站首頁右上角） */
enum class NetworkIndicator {
    OFFLINE,

    /** 待驗證、連不到公司，或資料不足 */
    ALERT,

    /** Wi-Fi 0～1 格 */
    SIGNAL_LOW,

    /** Wi-Fi 2 格 */
    SIGNAL_MID,

    /** Wi-Fi 3～4 格、有線網路或其他 */
    SIGNAL_FULL,
}

/**
 * 總判斷。前面的條件成立就不再往下看。
 *
 * 系統「未 VALIDATED」不列入判斷：醫院防火牆常擋 Android 的驗證網址，
 * 此時系統顯示未驗證但 App 其實能用，只有明確的 CAPTIVE_PORTAL 才算待驗證。
 */
fun resolveNetworkHealth(
    system: SystemNetworkCheck,
    captivePortal: Boolean,
    heartbeat: CloudCheck,
    api: CloudCheck,
): NetworkHealthState {
    if (system == SystemNetworkCheck.DISCONNECTED) return NetworkHealthState.SYSTEM_OFFLINE
    if (captivePortal) return NetworkHealthState.CAPTIVE_PORTAL
    if (heartbeat == CloudCheck.OK || api == CloudCheck.OK) return NetworkHealthState.NORMAL
    if (heartbeat == CloudCheck.FAIL) return NetworkHealthState.CLOUD_UNREACHABLE
    return NetworkHealthState.UNKNOWN
}

/** Wi-Fi 訊號格數 0～4（門檻同照護站開發者測試頁） */
fun wifiSignalLevelOf(rssi: Int): Int = when {
    rssi >= -55 -> 4
    rssi >= -67 -> 3
    rssi >= -75 -> 2
    rssi >= -85 -> 1
    else -> 0
}

/** 總判斷 → 圖示等級。UNKNOWN 顯示警示：還無法確認連得到公司 */
fun resolveNetworkIndicator(
    state: NetworkHealthState,
    transport: NetworkTransport,
    wifiRssi: Int?,
): NetworkIndicator {
    return when (state) {
        NetworkHealthState.SYSTEM_OFFLINE -> NetworkIndicator.OFFLINE
        NetworkHealthState.CAPTIVE_PORTAL,
        NetworkHealthState.CLOUD_UNREACHABLE,
        NetworkHealthState.UNKNOWN -> NetworkIndicator.ALERT

        NetworkHealthState.NORMAL -> {
            if (transport != NetworkTransport.WIFI || wifiRssi == null) return NetworkIndicator.SIGNAL_FULL
            when (wifiSignalLevelOf(wifiRssi)) {
                4, 3 -> NetworkIndicator.SIGNAL_FULL
                2 -> NetworkIndicator.SIGNAL_MID
                else -> NetworkIndicator.SIGNAL_LOW
            }
        }
    }
}

/** 真實 API 的單次結果 */
data class CloudApiResult(
    val success: Boolean,
    /** 單調時鐘時間點 */
    val timeMillis: Long,
    /** 寫入日誌用的原因，例如 "HTTP 200"、"UnknownHostException" */
    val reason: String,
)

/**
 * 心跳檢查：從斷線恢復後 [graceMillis] 內的 FAIL 視為 UNKNOWN。
 * 心跳來源在斷線期間累積的失敗，恢復後第一次檢查可能還沒重連完成。
 *
 * @param reconnectedAt 最近一次從斷線恢復的時間點；0 代表從未斷線，不套用寬限期
 */
fun heartbeatCheckOf(
    raw: CloudCheck,
    nowMillis: Long,
    reconnectedAt: Long,
    graceMillis: Long,
): CloudCheck {
    if (raw == CloudCheck.FAIL && reconnectedAt > 0 && nowMillis - reconnectedAt < graceMillis) {
        return CloudCheck.UNKNOWN
    }
    return raw
}

/**
 * 依最後一次 API 結果換算成檢查結果；超過保鮮時間視為 UNKNOWN。
 *
 * @param validAfter 最近一次從斷線恢復的時間點。早於此時間的結果是斷線前或斷線中留下的，視為 UNKNOWN
 */
fun apiCheckOf(
    last: CloudApiResult?,
    nowMillis: Long,
    freshMillis: Long,
    validAfter: Long = 0L,
): CloudCheck {
    if (last == null) return CloudCheck.UNKNOWN
    if (last.timeMillis < validAfter) return CloudCheck.UNKNOWN
    if (nowMillis - last.timeMillis > freshMillis) return CloudCheck.UNKNOWN
    return if (last.success) CloudCheck.OK else CloudCheck.FAIL
}

/**
 * 收到公司主機的 HTTP 回應時，判斷算不算連得到公司。
 *
 * - 403：公司後端在此情境不回 403，實務上代表被防火牆／Web Filter 攔截，算失敗。
 * - text/html：公司 API 不回 HTML，代表是公用網路的授權頁，算失敗。
 * - 其他回應（含 4xx、5xx）：代表連得到公司伺服器，算成功。
 */
fun isCloudReachableResponse(code: Int, contentType: String?): Boolean {
    if (code == 403) return false
    if (contentType != null && contentType.trim().startsWith("text/html", ignoreCase = true)) return false
    return true
}
