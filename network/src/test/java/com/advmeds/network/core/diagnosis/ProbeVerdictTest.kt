package com.advmeds.network.core.diagnosis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProbeVerdictTest {

    private val ok = ProbeResult(ProbeStatus.OK, httpCode = 200)
    private val notFound = ProbeResult(ProbeStatus.HTTP_ERROR, httpCode = 404)
    private val timeout = ProbeResult(ProbeStatus.TIMEOUT)
    private val dns = ProbeResult(ProbeStatus.DNS_FAILED)

    @Test
    fun `多個網址取最能代表連得到的結果`() {
        assertNull(ProbeVerdict.bestOf(emptyList()))
        assertEquals(ok, ProbeVerdict.bestOf(listOf(timeout, notFound, ok)))
        assertEquals(notFound, ProbeVerdict.bestOf(listOf(timeout, notFound)))
        assertEquals(timeout, ProbeVerdict.bestOf(listOf(timeout, dns)))
    }

    @Test
    fun `主動探測沒發現問題時結論為 null`() {
        val input = DiagnosisInput(hasNetwork = true, clockSkewMillis = 0L, external = ok, company = ok, service = ok)
        assertNull(ProbeVerdict.judge(input))
    }

    @Test
    fun `公司連不到時照 mWall 規則給結論`() {
        val allowlistedSite = DiagnosisInput(hasNetwork = true, external = timeout, company = timeout, service = timeout)
        assertEquals(Verdict.INTERNET_UNREACHABLE, ProbeVerdict.judge(allowlistedSite))
        assertEquals(Verdict.NO_NETWORK, ProbeVerdict.judge(DiagnosisInput(hasNetwork = false)))
    }

    @Test
    fun `有頁面錯誤資訊時仍回報 PAGE_NOT_RENDERED`() {
        val input = DiagnosisInput(hasNetwork = true, service = ok, pageFailure = PageFailure.NotRendered)
        assertEquals(Verdict.PAGE_NOT_RENDERED, ProbeVerdict.judge(input))
    }

    @Test
    fun `時鐘差超過一天即使連線正常也要回報`() {
        val input = DiagnosisInput(
            hasNetwork = true, clockSkewMillis = 48 * 60 * 60 * 1000L, external = ok, company = ok, service = ok,
        )
        assertEquals(Verdict.WRONG_CLOCK, ProbeVerdict.judge(input))
    }
}
