package com.advmeds.network.core.diagnosis

import kotlin.math.abs

/**
 * 把各項檢查結果收斂成畫面上顯示的單一結論。
 * 來源：mWall_Launcher core/diagnosis/DiagnosisJudge.kt（e294dffe）。判斷順序與條件不變。
 */
object DiagnosisJudge {

    const val CLOCK_TOLERANCE_MILLIS = 5 * 60 * 1000L

    /** 時鐘差到這個程度，即使沒有憑證錯誤也判為時鐘錯誤 */
    private const val CLOCK_SEVERE_MILLIS = 24 * 60 * 60 * 1000L

    fun judge(input: DiagnosisInput): Verdict {
        if (!input.hasNetwork) return Verdict.NO_NETWORK

        val service = input.service

        // 封閉內網對外網檢查來說看起來像登入頁，所以內網服務不套用待驗證判斷
        if (input.captivePortal && !input.serviceIsInternal && service?.isOk != true) {
            return Verdict.CAPTIVE_PORTAL
        }

        val pageCertificate = input.pageFailure as? PageFailure.Certificate
        val hasCertificateProblem =
            pageCertificate != null || service?.status == ProbeStatus.CERT_ERROR
        val skew = input.clockSkewMillis?.let { abs(it) }

        if (skew != null &&
            (skew > CLOCK_SEVERE_MILLIS || hasCertificateProblem && skew > CLOCK_TOLERANCE_MILLIS)
        ) {
            return Verdict.WRONG_CLOCK
        }

        if (hasCertificateProblem) {
            return when {
                pageCertificate?.dateInvalid != true -> Verdict.CERT_UNTRUSTED
                skew == null -> Verdict.CERT_DATE_UNKNOWN
                else -> Verdict.CERT_EXPIRED
            }
        }

        if (service != null && !service.isOk) {
            if (service.status == ProbeStatus.HTTP_ERROR) return httpVerdict(service.httpCode)

            if (input.serviceIsInternal) return Verdict.INTRANET_UNREACHABLE

            val companyUp = input.company?.isReachable == true
            val internetUp = input.external?.isOk == true

            return when {
                companyUp && internetUp -> Verdict.SERVICE_ONLY_UNREACHABLE
                companyUp -> Verdict.ONLY_ALLOWLISTED
                internetUp -> Verdict.COMPANY_UNREACHABLE
                else -> Verdict.INTERNET_UNREACHABLE
            }
        }

        (input.pageFailure as? PageFailure.Http)?.let { return httpVerdict(it.code) }

        return if (input.hasFailedResources) Verdict.RESOURCE_FAILED else Verdict.PAGE_NOT_RENDERED
    }

    private fun httpVerdict(code: Int?): Verdict =
        if (code != null && code >= 500) Verdict.SERVER_ERROR else Verdict.ACCESS_DENIED
}
