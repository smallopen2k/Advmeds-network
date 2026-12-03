package com.advmeds.network.core.diagnosis

/**
 * 畫面上顯示的公開錯誤碼：Chromium 網路錯誤名稱或 HTTP 狀態碼，任何人都查得到。
 * 我們自己的 [Verdict] 代碼只寫進日誌。沒有適合的公開碼時回傳 null，不顯示。
 *
 * 來源：mWall_Launcher core/diagnosis/StandardErrorCode.kt（e294dffe）。內容不變。
 */
object StandardErrorCode {

    private val chromiumError = Regex("ERR_[A-Z0-9_]+")

    fun of(
        verdict: Verdict,
        pageFailure: PageFailure?,
        service: ProbeResult?,
        certificate: PageFailure.Certificate?,
        failedResources: List<String>,
    ): String? {
        if (verdict == Verdict.NO_NETWORK) return "ERR_INTERNET_DISCONNECTED"
        // 失敗的請求只是「尚未登入公用網路」的結果，不是原因
        if (verdict == Verdict.CAPTIVE_PORTAL) return null

        val pageCertificate = pageFailure as? PageFailure.Certificate
        if (pageCertificate != null || service?.status == ProbeStatus.CERT_ERROR) {
            return pageCertificate?.errorName
                ?: certificate?.errorName
                // 只有我們自己的探測看到，無法得知憑證哪裡有問題
                ?: if (verdict == Verdict.WRONG_CLOCK) "ERR_CERT_DATE_INVALID"
                else "ERR_CERT_INVALID"
        }

        if (service?.status == ProbeStatus.HTTP_ERROR) return "HTTP ${service.httpCode}"

        return when (pageFailure) {
            is PageFailure.Http -> "HTTP ${pageFailure.code}"
            is PageFailure.Network -> chromiumError.find(pageFailure.description)?.value
            else -> null
        }
            ?: fromProbe(service)
            ?: failedResources.firstOrNull()?.let { fromResource(it, certificate) }
    }

    private fun fromProbe(service: ProbeResult?): String? = when (service?.status) {
        ProbeStatus.DNS_FAILED -> "ERR_NAME_NOT_RESOLVED"
        ProbeStatus.CONNECT_FAILED -> "ERR_CONNECTION_FAILED"
        ProbeStatus.TIMEOUT -> "ERR_CONNECTION_TIMED_OUT"
        else -> null
    }

    /** 項目格式為 "host/path  net::ERR_X"、"host/path  HTTP 404" 或 "host/path  SSL" */
    private fun fromResource(entry: String, certificate: PageFailure.Certificate?): String? {
        val reason = entry.substringAfterLast("  ")

        return when {
            reason.startsWith("HTTP ") -> reason
            reason == "SSL" -> certificate?.errorName ?: "ERR_CERT_INVALID"
            else -> chromiumError.find(reason)?.value
        }
    }
}
