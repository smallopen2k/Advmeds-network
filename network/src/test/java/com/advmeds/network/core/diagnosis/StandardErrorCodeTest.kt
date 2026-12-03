package com.advmeds.network.core.diagnosis

// 來源：mWall_Launcher app/src/test/.../StandardErrorCodeTest.kt（e294dffe），只改套件。

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StandardErrorCodeTest {

    private val ok = ProbeResult(ProbeStatus.OK, httpCode = 200)

    private fun code(
        verdict: Verdict,
        pageFailure: PageFailure? = PageFailure.NotRendered,
        service: ProbeResult? = ok,
        certificate: PageFailure.Certificate? = null,
        failed: List<String> = emptyList(),
    ) = StandardErrorCode.of(verdict, pageFailure, service, certificate, failed)

    private fun certificate(errorName: String) =
        PageFailure.Certificate(dateInvalid = false, issuer = "X", host = "h", errorName = errorName)

    @Test
    fun noNetwork() {
        assertEquals(
            "ERR_INTERNET_DISCONNECTED",
            code(Verdict.NO_NETWORK, pageFailure = null, service = null)
        )
    }

    @Test
    fun certificateErrorsUseWhatTheWebViewSaw() {
        val untrusted = certificate("ERR_CERT_AUTHORITY_INVALID")

        assertEquals(
            "ERR_CERT_AUTHORITY_INVALID",
            code(Verdict.CERT_UNTRUSTED, pageFailure = untrusted)
        )
        assertEquals(
            "ERR_CERT_INVALID",
            code(Verdict.CERT_UNTRUSTED, service = ProbeResult(ProbeStatus.CERT_ERROR))
        )
        assertEquals(
            "ERR_CERT_DATE_INVALID",
            code(Verdict.WRONG_CLOCK, service = ProbeResult(ProbeStatus.CERT_ERROR))
        )
    }

    @Test
    fun httpStatus() {
        assertEquals(
            "HTTP 502",
            code(Verdict.SERVER_ERROR, service = ProbeResult(ProbeStatus.HTTP_ERROR, httpCode = 502))
        )
        assertEquals("HTTP 500", code(Verdict.SERVER_ERROR, pageFailure = PageFailure.Http(500)))
    }

    @Test
    fun networkErrorPrefersTheWebViewDescription() {
        val dns = ProbeResult(ProbeStatus.DNS_FAILED)

        assertEquals(
            "ERR_CONNECTION_REFUSED",
            code(
                Verdict.SERVICE_ONLY_UNREACHABLE,
                pageFailure = PageFailure.Network("net::ERR_CONNECTION_REFUSED"),
                service = dns
            )
        )
        assertEquals(
            "ERR_NAME_NOT_RESOLVED",
            code(Verdict.SERVICE_ONLY_UNREACHABLE, service = dns)
        )
        assertEquals(
            "ERR_CONNECTION_TIMED_OUT",
            code(Verdict.INTRANET_UNREACHABLE, service = ProbeResult(ProbeStatus.TIMEOUT))
        )
    }

    @Test
    fun failedFileIsUsedWhenThePageItselfHadNoError() {
        assertEquals(
            "HTTP 404",
            code(Verdict.RESOURCE_FAILED, failed = listOf("host/app.js  HTTP 404"))
        )
        assertEquals(
            "ERR_BLOCKED_BY_CLIENT",
            code(Verdict.RESOURCE_FAILED, failed = listOf("host/a.js  net::ERR_BLOCKED_BY_CLIENT"))
        )
    }

    @Test
    fun noPublicCodeMeansNoCode() {
        assertNull(code(Verdict.PAGE_NOT_RENDERED))
        assertNull(
            code(
                Verdict.CAPTIVE_PORTAL,
                pageFailure = PageFailure.Network("net::ERR_CONNECTION_REFUSED"),
                service = ProbeResult(ProbeStatus.CONNECT_FAILED)
            )
        )
    }
}
