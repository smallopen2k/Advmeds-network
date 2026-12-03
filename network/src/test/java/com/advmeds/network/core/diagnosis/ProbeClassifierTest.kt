package com.advmeds.network.core.diagnosis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class ProbeClassifierTest {

    @Test
    fun `例外分類`() {
        assertEquals(ProbeStatus.DNS_FAILED, ProbeClassifier.classifyFailure(UnknownHostException("h")))
        assertEquals(ProbeStatus.TIMEOUT, ProbeClassifier.classifyFailure(SocketTimeoutException()))
        assertEquals(ProbeStatus.CONNECT_FAILED, ProbeClassifier.classifyFailure(ConnectException()))
        assertEquals(ProbeStatus.OTHER_ERROR, ProbeClassifier.classifyFailure(IllegalArgumentException()))
    }

    @Test
    fun `憑證真的被拒才算憑證錯誤`() {
        val rejected = SSLHandshakeException("handshake").apply { initCause(CertificateException("bad")) }
        assertEquals(ProbeStatus.CERT_ERROR, ProbeClassifier.classifyFailure(rejected))
        assertEquals(ProbeStatus.CERT_ERROR, ProbeClassifier.classifyFailure(SSLPeerUnverifiedException("x")))

        // 防火牆切斷 TLS 握手：有 SSL 例外但沒有憑證被拒
        assertEquals(ProbeStatus.CONNECT_FAILED, ProbeClassifier.classifyFailure(SSLHandshakeException("reset")))
        assertEquals(
            ProbeStatus.CONNECT_FAILED,
            ProbeClassifier.classifyFailure(IOException("wrapped", SSLHandshakeException("reset"))),
        )
    }

    @Test
    fun `回應分類`() {
        assertEquals(ProbeStatus.OK, ProbeClassifier.classifyResponse(200))
        assertEquals(ProbeStatus.OK, ProbeClassifier.classifyResponse(301))
        assertEquals(ProbeStatus.HTTP_ERROR, ProbeClassifier.classifyResponse(404))
        assertEquals(ProbeStatus.HTTP_ERROR, ProbeClassifier.classifyResponse(502))

        // generate_204 回其他狀態碼代表被攔截
        assertEquals(ProbeStatus.OK, ProbeClassifier.classifyResponse(204, expectedCode = 204))
        assertEquals(ProbeStatus.UNEXPECTED_RESPONSE, ProbeClassifier.classifyResponse(200, expectedCode = 204))
        assertEquals(ProbeStatus.UNEXPECTED_RESPONSE, ProbeClassifier.classifyResponse(302, expectedCode = 204))
    }

    @Test
    fun `伺服器時間加上快取 Age`() {
        assertNull(ProbeClassifier.serverTimeMillis(null, 10))
        assertEquals(1_000L, ProbeClassifier.serverTimeMillis(1_000L, null))
        assertEquals(11_000L, ProbeClassifier.serverTimeMillis(1_000L, 10))
    }
}
