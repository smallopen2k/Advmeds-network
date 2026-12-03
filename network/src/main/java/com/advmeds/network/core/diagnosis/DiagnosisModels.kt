package com.advmeds.network.core.diagnosis

/*
 * 出錯時主動診斷用的資料模型。
 * 來源：mWall_Launcher core/diagnosis/DiagnosisModels.kt（e294dffe）。內容不變，只改套件與註解。
 */

/** 從裝置請求一個網址的結果 */
enum class ProbeStatus {
    OK,
    DNS_FAILED,
    CONNECT_FAILED,
    TIMEOUT,
    CERT_ERROR,
    HTTP_ERROR,
    UNEXPECTED_RESPONSE,
    OTHER_ERROR
}

data class ProbeResult(
    val status: ProbeStatus,
    val httpCode: Int? = null,
    /** 回應標頭裡的伺服器時間，用來檢查裝置時鐘 */
    val serverTimeMillis: Long? = null,
) {
    val isOk get() = status == ProbeStatus.OK

    /** 伺服器有回應（即使是錯誤），代表網路路徑是通的 */
    val isReachable get() = status == ProbeStatus.OK || status == ProbeStatus.HTTP_ERROR
}

/** 頁面為什麼沒有出來（由 WebView 回報） */
sealed class PageFailure {
    data class Network(val description: String) : PageFailure()

    data class Http(val code: Int) : PageFailure()

    data class Certificate(
        /** 只有有效期間有問題時為 true */
        val dateInvalid: Boolean,
        val issuer: String?,
        val host: String?,
        /** Chromium 對此錯誤的名稱 */
        val errorName: String = "ERR_CERT_INVALID",
    ) : PageFailure()

    /** 沒有回報錯誤，但時間內沒有出現可見內容 */
    object NotRendered : PageFailure() {
        override fun toString() = "NotRendered"
    }
}

data class DiagnosisInput(
    val hasNetwork: Boolean,
    val captivePortal: Boolean = false,
    /** 裝置時間減伺服器時間；讀不到伺服器時間時為 null */
    val clockSkewMillis: Long? = null,
    /** 公司以外的主機，看醫院能不能連外網 */
    val external: ProbeResult? = null,
    /** 公司的另一台主機，看醫院能不能連到公司 */
    val company: ProbeResult? = null,
    /** 這台裝置設定要開的網址 */
    val service: ProbeResult? = null,
    /** 服務在醫院內網，此時 [external] 與 [company] 不重要 */
    val serviceIsInternal: Boolean = false,
    val pageFailure: PageFailure? = null,
    val hasFailedResources: Boolean = false,
)

/** 診斷結論。代碼已在 mWall 發佈，只可新增、不可改號 */
enum class Verdict(val code: String) {
    NO_NETWORK("NET-001"),
    CAPTIVE_PORTAL("NET-002"),
    SERVICE_ONLY_UNREACHABLE("NET-003"),
    ONLY_ALLOWLISTED("NET-004"),
    COMPANY_UNREACHABLE("NET-005"),
    INTERNET_UNREACHABLE("NET-006"),
    INTRANET_UNREACHABLE("NET-007"),
    WRONG_CLOCK("TIME-001"),
    CERT_DATE_UNKNOWN("TIME-002"),
    CERT_UNTRUSTED("SSL-001"),
    CERT_EXPIRED("SSL-002"),
    SERVER_ERROR("SRV-001"),
    ACCESS_DENIED("SRV-002"),
    PAGE_NOT_RENDERED("PAGE-001"),
    RESOURCE_FAILED("PAGE-002")
}
