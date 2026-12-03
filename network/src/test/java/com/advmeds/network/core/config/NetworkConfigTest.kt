package com.advmeds.network.core.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkConfigTest {

    @Test
    fun `沒給參數時使用預設清單`() {
        val config = NetworkConfig()
        assertEquals(NetworkConfig.DEFAULT_ALLOWLIST_IPS, config.resolvedAllowlistIps)
        assertEquals(NetworkConfig.DEFAULT_COMPANY_HOSTS, config.resolvedCompanyHosts)
        assertEquals(NetworkConfig.DEFAULT_COMPANY_PROBE_URLS, config.resolvedCompanyProbeUrls)
        assertEquals(NetworkConfig.DEFAULT_EXTERNAL_PROBE_URLS, config.resolvedExternalProbeUrls)
        assertEquals(NetworkConfig.DEFAULT_SERVER_TIME_URLS, config.resolvedServerTimeUrls)
    }

    @Test
    fun `預設加自訂時保留預設並去除重複`() {
        val config = NetworkConfig(
            allowlistIps = ListSetting.DefaultPlus(listOf("1.2.3.4", "43.212.164.41")),
        )
        assertEquals(
            listOf("43.212.164.41", "43.212.209.86", "1.2.3.4"),
            config.resolvedAllowlistIps,
        )
    }

    @Test
    fun `只用自訂時不含預設`() {
        val config = NetworkConfig(
            companyHosts = ListSetting.Only(listOf("thai-mphr-api.docloop.pro")),
        )
        assertEquals(listOf("thai-mphr-api.docloop.pro"), config.resolvedCompanyHosts)
        assertFalse(config.isCompanyHost("mphr-api.docloop.pro"))
    }

    @Test
    fun `只用自訂且為空清單代表不使用此項目`() {
        val config = NetworkConfig(externalProbeUrls = ListSetting.Only(emptyList()))
        assertTrue(config.resolvedExternalProbeUrls.isEmpty())
    }

    @Test
    fun `公司主機比對不分大小寫`() {
        val config = NetworkConfig(companyHosts = ListSetting.DefaultPlus(listOf("Extra.Example.COM")))
        assertTrue(config.isCompanyHost("MPHR-API.docloop.pro"))
        assertTrue(config.isCompanyHost("extra.example.com"))
        assertFalse(config.isCompanyHost("www.google.com"))
    }

    @Test
    fun `白名單比對`() {
        val allowlist = NetworkConfig.DEFAULT_ALLOWLIST_IPS
        assertEquals(AllowlistMatch.UNRESOLVED, matchAllowlist(emptyList(), allowlist))
        assertEquals(
            AllowlistMatch.ALL_ALLOWED,
            matchAllowlist(listOf("43.212.209.86", "43.212.164.41"), allowlist),
        )
        assertEquals(
            AllowlistMatch.SOME_NOT_ALLOWED,
            matchAllowlist(listOf("43.212.164.41", "52.69.247.250"), allowlist),
        )
        assertEquals(AllowlistMatch.NONE_ALLOWED, matchAllowlist(listOf("52.69.247.250"), allowlist))
    }
}
