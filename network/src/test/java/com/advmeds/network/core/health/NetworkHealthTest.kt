package com.advmeds.network.core.health

import com.advmeds.network.core.config.NetworkConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 驗證網路狀態總判斷與各分項的純函式。
 * 來源：照護站 NetworkHealthStateTest.kt（efa20c07）；SignalR 改名為心跳（heartbeat），保鮮時間與寬限期改由參數傳入。
 */
class NetworkHealthTest {

    private val connected = SystemNetworkCheck.CONNECTED
    private val disconnected = SystemNetworkCheck.DISCONNECTED

    private companion object {
        const val FRESH = NetworkConfig.DEFAULT_API_RESULT_FRESH_MILLIS
        const val GRACE = NetworkConfig.DEFAULT_HEARTBEAT_RECONNECT_GRACE_MILLIS
    }

    //region resolveNetworkHealth

    @Test
    fun `系統沒有網路時一律為 SYSTEM_OFFLINE`() {
        for (captive in listOf(true, false)) {
            for (heartbeat in CloudCheck.values()) {
                for (api in CloudCheck.values()) {
                    assertEquals(
                        NetworkHealthState.SYSTEM_OFFLINE,
                        resolveNetworkHealth(disconnected, captive, heartbeat, api)
                    )
                }
            }
        }
    }

    @Test
    fun `有網路且待驗證時一律為 CAPTIVE_PORTAL`() {
        for (heartbeat in CloudCheck.values()) {
            for (api in CloudCheck.values()) {
                assertEquals(
                    NetworkHealthState.CAPTIVE_PORTAL,
                    resolveNetworkHealth(connected, true, heartbeat, api)
                )
            }
        }
    }

    @Test
    fun `心跳或 API 任一成功即為 NORMAL`() {
        for (other in CloudCheck.values()) {
            assertEquals(NetworkHealthState.NORMAL, resolveNetworkHealth(connected, false, CloudCheck.OK, other))
            assertEquals(NetworkHealthState.NORMAL, resolveNetworkHealth(connected, false, other, CloudCheck.OK))
        }
    }

    @Test
    fun `心跳失敗且 API 失敗或未知時為 CLOUD_UNREACHABLE`() {
        assertEquals(
            NetworkHealthState.CLOUD_UNREACHABLE,
            resolveNetworkHealth(connected, false, CloudCheck.FAIL, CloudCheck.FAIL)
        )
        assertEquals(
            NetworkHealthState.CLOUD_UNREACHABLE,
            resolveNetworkHealth(connected, false, CloudCheck.FAIL, CloudCheck.UNKNOWN)
        )
    }

    @Test
    fun `心跳未知時，API 失敗或未知都只算 UNKNOWN`() {
        assertEquals(
            NetworkHealthState.UNKNOWN,
            resolveNetworkHealth(connected, false, CloudCheck.UNKNOWN, CloudCheck.FAIL)
        )
        assertEquals(
            NetworkHealthState.UNKNOWN,
            resolveNetworkHealth(connected, false, CloudCheck.UNKNOWN, CloudCheck.UNKNOWN)
        )
    }

    //endregion

    //region apiCheckOf

    @Test
    fun `沒有 API 結果時為 UNKNOWN`() {
        assertEquals(CloudCheck.UNKNOWN, apiCheckOf(null, 1_000L, FRESH))
    }

    @Test
    fun `保鮮時間內依結果回傳 OK 或 FAIL`() {
        val ok = CloudApiResult(success = true, timeMillis = 1_000L, reason = "HTTP 200")
        val fail = CloudApiResult(success = false, timeMillis = 1_000L, reason = "UnknownHostException")
        val now = 1_000L + FRESH

        assertEquals(CloudCheck.OK, apiCheckOf(ok, now, FRESH))
        assertEquals(CloudCheck.FAIL, apiCheckOf(fail, now, FRESH))
    }

    @Test
    fun `早於恢復連線時間的結果視為 UNKNOWN`() {
        val fail = CloudApiResult(success = false, timeMillis = 1_000L, reason = "UnknownHostException")
        assertEquals(CloudCheck.UNKNOWN, apiCheckOf(fail, 2_000L, FRESH, validAfter = 1_500L))
        assertEquals(CloudCheck.FAIL, apiCheckOf(fail, 2_000L, FRESH, validAfter = 1_000L))
    }

    @Test
    fun `恢復連線後寬限期內的心跳失敗視為 UNKNOWN`() {
        val reconnectedAt = 10_000L
        assertEquals(
            CloudCheck.UNKNOWN,
            heartbeatCheckOf(CloudCheck.FAIL, reconnectedAt + GRACE - 1, reconnectedAt, GRACE)
        )
        assertEquals(
            CloudCheck.FAIL,
            heartbeatCheckOf(CloudCheck.FAIL, reconnectedAt + GRACE, reconnectedAt, GRACE)
        )
        // 寬限期內的成功照常採用；從未斷線（reconnectedAt = 0）不套用寬限期
        assertEquals(CloudCheck.OK, heartbeatCheckOf(CloudCheck.OK, reconnectedAt + 1, reconnectedAt, GRACE))
        assertEquals(CloudCheck.FAIL, heartbeatCheckOf(CloudCheck.FAIL, 1_000L, 0L, GRACE))
    }

    @Test
    fun `超過保鮮時間視為 UNKNOWN`() {
        val ok = CloudApiResult(success = true, timeMillis = 1_000L, reason = "HTTP 200")
        val now = 1_000L + FRESH + 1

        assertEquals(CloudCheck.UNKNOWN, apiCheckOf(ok, now, FRESH))
    }

    //endregion

    //region isCloudReachableResponse

    @Test
    fun `一般 HTTP 回應都算連得到雲端`() {
        for (code in listOf(200, 204, 400, 401, 404, 485, 500, 503)) {
            assertTrue("code=$code", isCloudReachableResponse(code, "application/json; charset=utf-8"))
        }
        assertTrue(isCloudReachableResponse(200, null))
    }

    @Test
    fun `403 視為被防火牆攔截`() {
        assertFalse(isCloudReachableResponse(403, "application/json"))
    }

    @Test
    fun `HTML 回應視為公用網路授權頁`() {
        assertFalse(isCloudReachableResponse(200, "text/html"))
        assertFalse(isCloudReachableResponse(200, "text/html; charset=UTF-8"))
        assertFalse(isCloudReachableResponse(200, "TEXT/HTML"))
    }

    //endregion

    //region resolveNetworkIndicator

    @Test
    fun `系統沒有網路顯示 OFFLINE`() {
        assertEquals(
            NetworkIndicator.OFFLINE,
            resolveNetworkIndicator(NetworkHealthState.SYSTEM_OFFLINE, NetworkTransport.NONE, null)
        )
    }

    @Test
    fun `待驗證、連不到雲端、資料不足都顯示 ALERT，不看訊號`() {
        for (state in listOf(
            NetworkHealthState.CAPTIVE_PORTAL,
            NetworkHealthState.CLOUD_UNREACHABLE,
            NetworkHealthState.UNKNOWN,
        )) {
            assertEquals(NetworkIndicator.ALERT, resolveNetworkIndicator(state, NetworkTransport.WIFI, -40))
            assertEquals(NetworkIndicator.ALERT, resolveNetworkIndicator(state, NetworkTransport.ETHERNET, null))
        }
    }

    @Test
    fun `正常的 Wi-Fi 依訊號格數顯示`() {
        val normal = NetworkHealthState.NORMAL
        val wifi = NetworkTransport.WIFI
        assertEquals(NetworkIndicator.SIGNAL_FULL, resolveNetworkIndicator(normal, wifi, -50))
        assertEquals(NetworkIndicator.SIGNAL_FULL, resolveNetworkIndicator(normal, wifi, -67))
        assertEquals(NetworkIndicator.SIGNAL_MID, resolveNetworkIndicator(normal, wifi, -68))
        assertEquals(NetworkIndicator.SIGNAL_MID, resolveNetworkIndicator(normal, wifi, -75))
        assertEquals(NetworkIndicator.SIGNAL_LOW, resolveNetworkIndicator(normal, wifi, -76))
        assertEquals(NetworkIndicator.SIGNAL_LOW, resolveNetworkIndicator(normal, wifi, -95))
    }

    @Test
    fun `正常的有線網路或讀不到訊號時顯示滿格`() {
        val normal = NetworkHealthState.NORMAL
        assertEquals(NetworkIndicator.SIGNAL_FULL, resolveNetworkIndicator(normal, NetworkTransport.ETHERNET, null))
        assertEquals(NetworkIndicator.SIGNAL_FULL, resolveNetworkIndicator(normal, NetworkTransport.OTHER, null))
        assertEquals(NetworkIndicator.SIGNAL_FULL, resolveNetworkIndicator(normal, NetworkTransport.WIFI, null))
    }

    //endregion
}
