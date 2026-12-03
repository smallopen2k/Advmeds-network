package com.advmeds.network.core.diagnosis

import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * 探測結果分類。
 * 來源：mWall_Launcher NetworkDiagnostics.probe() 的分類規則（e294dffe），抽成純函式，
 * 讓第二階段的探測器與照護站攔截器共用，並能用單元測試覆蓋。
 */
object ProbeClassifier {

    /**
     * 請求拋出例外時的分類。
     *
     * 防火牆切斷 TLS 握手也會拋出 SSL 例外，所以沿著 cause 找到「憑證真的被拒」才算 [ProbeStatus.CERT_ERROR]。
     */
    fun classifyFailure(error: Throwable): ProbeStatus = when (error) {
        is UnknownHostException -> ProbeStatus.DNS_FAILED
        // SocketTimeoutException 也是 InterruptedIOException
        is InterruptedIOException -> ProbeStatus.TIMEOUT
        is IOException -> {
            val rejectedCertificate = generateSequence<Throwable>(error) { it.cause }
                .any { it is CertificateException || it is SSLPeerUnverifiedException }
            if (rejectedCertificate) ProbeStatus.CERT_ERROR else ProbeStatus.CONNECT_FAILED
        }
        else -> ProbeStatus.OTHER_ERROR
    }

    /**
     * 收到回應時的分類。
     *
     * @param expectedCode 有值時（例如 generate_204 的 204），其他狀態碼都代表被別的東西攔截回應
     *   （登入頁、封鎖頁），且呼叫端不應跟隨轉址。
     */
    fun classifyResponse(code: Int, expectedCode: Int? = null): ProbeStatus = when {
        expectedCode != null && code != expectedCode -> ProbeStatus.UNEXPECTED_RESPONSE
        expectedCode == null && code >= 400 -> ProbeStatus.HTTP_ERROR
        else -> ProbeStatus.OK
    }

    /**
     * 回應的伺服器時間：快取回應帶的是原始 Date，要加上 Age（秒）。
     *
     * @param dateMillis Date 標頭；沒有時回傳 null
     */
    fun serverTimeMillis(dateMillis: Long?, ageSeconds: Long?): Long? =
        dateMillis?.plus((ageSeconds ?: 0L) * 1000L)
}
