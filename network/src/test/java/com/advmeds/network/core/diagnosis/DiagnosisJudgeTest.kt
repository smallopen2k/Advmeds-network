package com.advmeds.network.core.diagnosis

// 來源：mWall_Launcher app/src/test/.../DiagnosisJudgeTest.kt（e294dffe），只改套件。

import com.advmeds.network.core.diagnosis.DiagnosisJudge.judge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class DiagnosisJudgeTest {

    private val ok = ProbeResult(ProbeStatus.OK, httpCode = 200)
    private val timeout = ProbeResult(ProbeStatus.TIMEOUT)
    private val certError = ProbeResult(ProbeStatus.CERT_ERROR)
    private val untrusted = PageFailure.Certificate(dateInvalid = false, issuer = "X", host = "h")
    private val expired = PageFailure.Certificate(dateInvalid = true, issuer = "X", host = "h")

    private fun input(
        external: ProbeResult = ok,
        company: ProbeResult = ok,
        service: ProbeResult = ok,
        pageFailure: PageFailure? = PageFailure.NotRendered,
        clockSkewMillis: Long? = 0L,
        captivePortal: Boolean = false,
        hasFailedResources: Boolean = false,
    ) = DiagnosisInput(
        hasNetwork = true,
        captivePortal = captivePortal,
        clockSkewMillis = clockSkewMillis,
        external = external,
        company = company,
        service = service,
        pageFailure = pageFailure,
        hasFailedResources = hasFailedResources,
    )

    @Test
    fun noNetworkWinsOverEverything() {
        assertEquals(Verdict.NO_NETWORK, judge(DiagnosisInput(hasNetwork = false)))
    }

    @Test
    fun captivePortalOnlyWhenServiceIsNotReachable() {
        assertEquals(Verdict.CAPTIVE_PORTAL, judge(input(service = timeout, captivePortal = true)))
        assertEquals(Verdict.PAGE_NOT_RENDERED, judge(input(captivePortal = true)))
    }

    @Test
    fun reachabilityCombinations() {
        assertEquals(Verdict.SERVICE_ONLY_UNREACHABLE, judge(input(service = timeout)))
        assertEquals(
            Verdict.ONLY_ALLOWLISTED,
            judge(input(external = timeout, service = timeout))
        )
        assertEquals(
            Verdict.COMPANY_UNREACHABLE,
            judge(input(company = timeout, service = timeout))
        )
        assertEquals(
            Verdict.INTERNET_UNREACHABLE,
            judge(input(external = timeout, company = timeout, service = timeout))
        )
    }

    @Test
    fun companyAnsweringWithAnHttpErrorStillCountsAsReachable() {
        val company = ProbeResult(ProbeStatus.HTTP_ERROR, httpCode = 404)

        assertEquals(
            Verdict.SERVICE_ONLY_UNREACHABLE,
            judge(input(company = company, service = timeout))
        )
    }

    @Test
    fun certificateProblems() {
        assertEquals(Verdict.CERT_UNTRUSTED, judge(input(service = certError)))
        assertEquals(Verdict.CERT_UNTRUSTED, judge(input(pageFailure = untrusted)))
        assertEquals(Verdict.CERT_EXPIRED, judge(input(pageFailure = expired)))
        assertEquals(
            Verdict.CERT_DATE_UNKNOWN,
            judge(input(pageFailure = expired, clockSkewMillis = null))
        )
    }

    @Test
    fun wrongClockExplainsCertificateErrors() {
        val tenMinutes = 10 * 60 * 1000L

        assertEquals(
            Verdict.WRONG_CLOCK,
            judge(input(pageFailure = untrusted, clockSkewMillis = -tenMinutes))
        )
        // A few minutes off must not hide an unrelated problem.
        assertEquals(
            Verdict.SERVICE_ONLY_UNREACHABLE,
            judge(input(service = timeout, clockSkewMillis = tenMinutes))
        )
        assertEquals(
            Verdict.WRONG_CLOCK,
            judge(input(service = timeout, clockSkewMillis = 48 * 60 * 60 * 1000L))
        )
    }

    @Test
    fun httpErrors() {
        assertEquals(
            Verdict.SERVER_ERROR,
            judge(input(service = ProbeResult(ProbeStatus.HTTP_ERROR, httpCode = 502)))
        )
        assertEquals(
            Verdict.ACCESS_DENIED,
            judge(input(service = ProbeResult(ProbeStatus.HTTP_ERROR, httpCode = 403)))
        )
        assertEquals(Verdict.SERVER_ERROR, judge(input(pageFailure = PageFailure.Http(500))))
    }

    @Test
    fun intranetServiceIgnoresTheOutsideChecks() {
        val closed = input(external = timeout, company = timeout, service = timeout)
            .copy(serviceIsInternal = true, captivePortal = true)
        assertEquals(Verdict.INTRANET_UNREACHABLE, judge(closed))

        val reachable = input(external = timeout, company = timeout)
            .copy(serviceIsInternal = true)
        assertEquals(Verdict.PAGE_NOT_RENDERED, judge(reachable))
    }

    @Test
    fun internalAddresses() {
        fun internal(ip: String) =
            InternalAddress.isInternalService("host.example.com", listOf(InetAddress.getByName(ip)))

        assertTrue(internal("10.1.2.3"))
        assertTrue(internal("172.16.0.9"))
        assertTrue(internal("192.168.1.10"))
        assertTrue(internal("fd12::1"))
        assertFalse(internal("8.8.8.8"))
        assertFalse(internal("172.32.0.1"))

        assertTrue(InternalAddress.isInternalService("his-server", emptyList()))
        assertTrue(InternalAddress.isInternalService("kiosk.hospital.local", emptyList()))
        assertFalse(InternalAddress.isInternalService("mwall.docloop.pro", emptyList()))
    }

    @Test
    fun reachableServiceWithBlankPage() {
        assertEquals(Verdict.PAGE_NOT_RENDERED, judge(input()))
        assertEquals(Verdict.RESOURCE_FAILED, judge(input(hasFailedResources = true)))
    }
}
