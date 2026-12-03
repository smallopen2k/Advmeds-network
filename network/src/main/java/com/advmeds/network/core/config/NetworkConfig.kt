package com.advmeds.network.core.config

/**
 * 網路偵測設定。所有項目都可不給，不給就用預設值。
 *
 * 預設值來源：雲端組防火牆白名單文件（2026-12-03），僅適用台灣正式環境；
 * 泰國或測試環境請用 [ListSetting.Only] 傳入自己的設定。
 */
data class NetworkConfig(
    /** 醫院防火牆應放行的公司 IP */
    val allowlistIps: ListSetting<String> = ListSetting.UseDefault,
    /** 公司主機名稱：連得到任一台即視為連得到公司 */
    val companyHosts: ListSetting<String> = ListSetting.UseDefault,
    /**
     * 主動探測公司用的網址：任一個有回應（含 HTTP 錯誤）即視為連得到公司。
     * 不可給空清單：沒有公司網址時無法判斷，報告會同時是「未發現問題」與「連不到公司」。
     */
    val companyProbeUrls: ListSetting<String> = ListSetting.UseDefault,
    /** 外網探測網址：只當附帶資訊，不影響正常／異常判斷（計畫書決策 6） */
    val externalProbeUrls: ListSetting<String> = ListSetting.UseDefault,
    /** 讀伺服器時間的網址：用 HTTP，憑證失敗時仍能從 Date 標頭讀到時間 */
    val serverTimeUrls: ListSetting<String> = ListSetting.UseDefault,
    /** 真實 API 結果的保鮮時間，超過視為未知 */
    val apiResultFreshMillis: Long = DEFAULT_API_RESULT_FRESH_MILLIS,
    /** 從斷線恢復後，心跳失敗不採用的時間 */
    val heartbeatReconnectGraceMillis: Long = DEFAULT_HEARTBEAT_RECONNECT_GRACE_MILLIS,
) {

    val resolvedAllowlistIps: List<String> get() = allowlistIps.resolve(DEFAULT_ALLOWLIST_IPS)

    val resolvedCompanyHosts: List<String>
        get() = companyHosts.resolve(DEFAULT_COMPANY_HOSTS).map { it.lowercase() }.distinct()

    val resolvedCompanyProbeUrls: List<String> get() = companyProbeUrls.resolve(DEFAULT_COMPANY_PROBE_URLS)

    val resolvedExternalProbeUrls: List<String> get() = externalProbeUrls.resolve(DEFAULT_EXTERNAL_PROBE_URLS)

    val resolvedServerTimeUrls: List<String> get() = serverTimeUrls.resolve(DEFAULT_SERVER_TIME_URLS)

    /** 主機名稱是否為公司主機（不分大小寫） */
    fun isCompanyHost(host: String): Boolean = resolvedCompanyHosts.contains(host.lowercase())

    companion object {
        val DEFAULT_ALLOWLIST_IPS = listOf("43.212.164.41", "43.212.209.86")

        val DEFAULT_COMPANY_HOSTS = listOf("mphr.docloop.pro", "mphr-api.docloop.pro")

        /** 同 mWall 的 COMPANY_URL */
        val DEFAULT_COMPANY_PROBE_URLS = listOf("https://mphr.docloop.pro/login")

        /** 回 204 且內容為空；其他回應代表被攔截 */
        val DEFAULT_EXTERNAL_PROBE_URLS = listOf("https://www.google.com/generate_204")

        /** 80 port 回 301 並帶 Date 標頭（2026-12-03 開發機查證） */
        val DEFAULT_SERVER_TIME_URLS = listOf("http://mphr.docloop.pro")

        /** 照護站現值 */
        const val DEFAULT_API_RESULT_FRESH_MILLIS = 3 * 60 * 1000L

        /** 照護站現值：給 SignalR 約 6 輪檢查的時間重連 */
        const val DEFAULT_HEARTBEAT_RECONNECT_GRACE_MILLIS = 90_000L
    }
}
