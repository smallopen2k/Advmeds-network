package com.advmeds.network

import org.junit.Assert.assertEquals
import org.junit.Test

/** 確認單元測試環境可執行，並確保程式內版本號與 gradle.properties 一致 */
class AdvmedsNetworkTest {
    @Test
    fun versionMatchesGradleProperties() {
        val properties = java.util.Properties()
        java.io.File("../gradle.properties").inputStream().use { properties.load(it) }
        assertEquals(properties.getProperty("LIBRARY_VERSION_NAME"), AdvmedsNetwork.VERSION)
    }
}
