package com.advmeds.network.core.health

/**
 * 各項檢查結果與總判斷，供 UI 與日誌使用。
 * 來源：照護站 NetworkHealthState.kt 的 NetworkHealthSnapshot（efa20c07），signalR 改名為 heartbeat。
 */
data class NetworkHealthSnapshot(
    val system: SystemNetworkCheck,
    val captivePortal: Boolean,
    val heartbeat: CloudCheck,
    val api: CloudCheck,
    val state: NetworkHealthState,
    val transport: NetworkTransport = NetworkTransport.NONE,
    /** Wi-Fi 訊號強度（dBm）；非 Wi-Fi、讀不到或沒有權限時為 null */
    val wifiRssi: Int? = null,
    val indicator: NetworkIndicator = resolveNetworkIndicator(state, transport, wifiRssi),
)
