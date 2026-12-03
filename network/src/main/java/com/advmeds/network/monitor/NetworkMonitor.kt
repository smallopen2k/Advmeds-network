package com.advmeds.network.monitor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.advmeds.network.NetworkLogger
import com.advmeds.network.core.config.NetworkConfig
import com.advmeds.network.core.health.CloudApiResult
import com.advmeds.network.core.health.CloudCheck
import com.advmeds.network.core.health.NetworkHealthSnapshot
import com.advmeds.network.core.health.NetworkHealthState
import com.advmeds.network.core.health.NetworkTransport
import com.advmeds.network.core.health.SystemNetworkCheck
import com.advmeds.network.core.health.apiCheckOf
import com.advmeds.network.core.health.heartbeatCheckOf
import com.advmeds.network.core.health.isCloudReachableResponse
import com.advmeds.network.core.health.resolveNetworkHealth
import com.advmeds.network.probe.ActiveProber
import com.advmeds.network.probe.ProbeReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 持續監看網路狀態，輸出總判斷。
 *
 * 來源：照護站 NetworkHealthRepo（efa20c07），舊 Android 相容處理全部保留。差異：
 * - SignalR 改為使用端呼叫 [reportHeartbeat] 回報，Library 不依賴任何心跳實作。
 * - 公司 API 結果由 [CompanyApiInterceptor] 或使用端呼叫 [recordApiResponse]／[recordApiFailure] 回報。
 * - 進入 [NetworkHealthState.CLOUD_UNREACHABLE] 時自動主動探測一次（計畫書決策 12），
 *   結果放在 [lastProbe]，只當診斷細節，**不影響總判斷**。
 *
 * 沒有心跳來源的 App：只有 API 成功能判為正常；API 失敗只會是 UNKNOWN（同照護站規則：
 * 單一請求失敗不足以斷定連不到）。需要判斷時請呼叫 [probeNow]。
 *
 * 使用方式：建立一個（建議整個 App 只有一個），呼叫 [start]；不再需要時呼叫 [stop]，stop 後不可再 start。
 */
class NetworkMonitor(
    context: Context,
    config: NetworkConfig = NetworkConfig(),
    private val logger: NetworkLogger = NetworkLogger.NONE,
    private val prober: ActiveProber = ActiveProber(context, config, logger = logger),
    /** 日誌中心跳來源的名稱，例如照護站傳 "SignalR"，讓日誌沿用原本的關鍵字 */
    private val heartbeatLogName: String = "心跳",
) {

    /** 設定放在 Flow 裡，[updateConfig] 後總判斷立即重算 */
    private val configFlow = MutableStateFlow(config)

    /** 目前使用的設定，用 [updateConfig] 更換 */
    val config: NetworkConfig get() = configFlow.value

    private val appContext = context.applicationContext

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val wifiManager =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    /** 沒有收到 onAvailable 前視為沒有網路 */
    private val systemNetwork = MutableStateFlow(SystemNetworkCheck.DISCONNECTED)
    private val captivePortal = MutableStateFlow(false)
    private val heartbeat = MutableStateFlow(CloudCheck.UNKNOWN)
    private val transport = MutableStateFlow(NetworkTransport.NONE)
    private val wifiRssi = MutableStateFlow<Int?>(null)
    private val _lastApiResult = MutableStateFlow<CloudApiResult?>(null)

    /** 最近一次公司 API 結果（含原因與時間），供使用端的除錯畫面顯示；照護站對應原本的 CloudApiHealthProbe.lastResult */
    val lastApiResult: StateFlow<CloudApiResult?> = _lastApiResult.asStateFlow()

    /** 系統網路最近一次從斷線恢復的時間點，早於此時間的結果不採用 */
    private val connectedSince = MutableStateFlow(0L)

    /** 目前使用中的網路，用來忽略舊網路遲到的 onLost */
    @Volatile
    private var currentNetwork: Network? = null

    private var callback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var started = false

    private val _lastProbe = MutableStateFlow<ProbeReport?>(null)

    /** 最近一次主動探測結果（自動或手動），只當診斷細節 */
    val lastProbe: StateFlow<ProbeReport?> = _lastProbe.asStateFlow()

    private val probeMutex = Mutex()
    private var autoProbeJob: Job? = null

    /** 定時觸發，讓 API 結果過期、心跳寬限期結束時能重新計算 */
    private val freshTicker = flow {
        while (currentCoroutineContext().isActive) {
            emit(Unit)
            delay(FRESH_CHECK_INTERVAL_MILLIS)
        }
    }

    private val heartbeatCheck = combine(heartbeat, connectedSince, freshTicker, configFlow) { raw, since, _, cfg ->
        heartbeatCheckOf(raw, SystemClock.elapsedRealtime(), reconnectedAt = since, graceMillis = cfg.heartbeatReconnectGraceMillis)
    }

    private val apiCheck = combine(_lastApiResult, freshTicker, connectedSince, configFlow) { last, _, since, cfg ->
        apiCheckOf(last, SystemClock.elapsedRealtime(), cfg.apiResultFreshMillis, validAfter = since)
    }

    val snapshot: StateFlow<NetworkHealthSnapshot> =
        combine(
            systemNetwork,
            captivePortal,
            heartbeatCheck,
            apiCheck,
            combine(transport, wifiRssi) { transport, rssi -> transport to rssi },
        ) { system, captive, heartbeat, api, link ->
            NetworkHealthSnapshot(
                system = system,
                captivePortal = captive,
                heartbeat = heartbeat,
                api = api,
                state = resolveNetworkHealth(system, captive, heartbeat, api),
                transport = link.first,
                wifiRssi = link.second,
            )
        }.stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = NetworkHealthSnapshot(
                system = SystemNetworkCheck.DISCONNECTED,
                captivePortal = false,
                heartbeat = CloudCheck.UNKNOWN,
                api = CloudCheck.UNKNOWN,
                state = NetworkHealthState.SYSTEM_OFFLINE,
            ),
        )

    /** 開始監看。重複呼叫無作用 */
    fun start() {
        if (started) return
        started = true
        seedCurrentNetwork()
        registerNetworkCallback()
        pollWifiRssi()
        observeStateChange()
    }

    /** 停止監看並釋放資源。stop 後不可再 start */
    fun stop() {
        callback?.let { runCatching { connectivityManager.unregisterNetworkCallback(it) } }
        callback = null
        scope.cancel()
    }

    /**
     * 回報心跳來源（例如 SignalR）目前是否連上。
     * 照護站對應原本的 showSignalROfflineObservable：offline=true 時傳 false。
     */
    fun reportHeartbeat(connected: Boolean) {
        heartbeat.value = if (connected) CloudCheck.OK else CloudCheck.FAIL
    }

    /**
     * 更換設定（例如使用端讀完伺服器網址後，才知道公司主機與探測網址）。
     * - 之後的 API 記錄、心跳寬限、API 有效期與主動探測都改用新設定，總判斷立即重算。
     * - 公司主機改變時清掉舊的 API 結果：舊伺服器的成功不能代表新伺服器連得到。
     * - 心跳與 [lastProbe] 保留：心跳由使用端重新回報；探測結果只是診斷細節。
     * - 傳入自訂 [ActiveProber] 時，它的設定也會一起被換掉。
     *
     * 若要「設定好主機前不記錄任何 API 結果」（照護站原本的行為）：建立時給
     * `companyHosts = ListSetting.Only(emptyList())`，讀完設定呼叫本函式後再 [start]。
     */
    fun updateConfig(config: NetworkConfig) {
        val hostsChanged = config.resolvedCompanyHosts != this.config.resolvedCompanyHosts
        prober.config = config
        if (hostsChanged) _lastApiResult.value = null
        configFlow.value = config
        logger.log("NetworkMonitor 設定更新：公司主機=${config.resolvedCompanyHosts}　公司探測=${config.resolvedCompanyProbeUrls}", null)
    }

    /** 收到 HTTP 回應時呼叫；非公司主機會被忽略 */
    fun recordApiResponse(host: String, code: Int, contentType: String?) {
        runCatching {
            if (!config.isCompanyHost(host)) return
            _lastApiResult.value = CloudApiResult(
                success = isCloudReachableResponse(code, contentType),
                timeMillis = SystemClock.elapsedRealtime(),
                reason = "HTTP $code${contentType?.let { " $it" } ?: ""}",
            )
        }.onFailure { logger.log("NetworkMonitor recordApiResponse 失敗", it) }
    }

    /** 請求拋出 IOException 時呼叫；被取消的請求與非公司主機會被忽略 */
    fun recordApiFailure(host: String, error: Throwable, isCanceled: Boolean) {
        runCatching {
            if (isCanceled) return
            if (!config.isCompanyHost(host)) return
            _lastApiResult.value = CloudApiResult(
                success = false,
                timeMillis = SystemClock.elapsedRealtime(),
                reason = error.javaClass.simpleName,
            )
        }.onFailure { logger.log("NetworkMonitor recordApiFailure 失敗", it) }
    }

    /** 手動主動探測一次（例如工程師測試頁的按鈕）。同時只會有一次探測在跑 */
    suspend fun probeNow(serviceUrl: String? = null): ProbeReport = probeMutex.withLock {
        prober.check(serviceUrl).also { _lastProbe.value = it }
    }

    private fun registerNetworkCallback() {
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                currentNetwork = network
                // 從斷線恢復時，斷線期間留下的心跳失敗不能代表目前網路，重設為未知；切換網路（未經過斷線）不重設
                if (systemNetwork.value == SystemNetworkCheck.DISCONNECTED) {
                    connectedSince.value = SystemClock.elapsedRealtime()
                    heartbeat.value = CloudCheck.UNKNOWN
                }
                systemNetwork.value = SystemNetworkCheck.CONNECTED
                // Android 8 之前不保證 onAvailable 之後會呼叫 onCapabilitiesChanged，主動讀一次
                applyCapabilities(runCatching { connectivityManager.getNetworkCapabilities(network) }.getOrNull())
                prober.rememberTransport()
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                if (network != currentNetwork) return
                applyCapabilities(networkCapabilities)
            }

            override fun onLost(network: Network) {
                // 切換網路時，舊網路的 onLost 可能晚於新網路的 onAvailable，此時不算斷線
                if (currentNetwork != null && network != currentNetwork) return
                markDisconnected()
            }

            override fun onUnavailable() {
                markDisconnected()
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                connectivityManager.registerDefaultNetworkCallback(networkCallback)
            } else {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                connectivityManager.registerNetworkCallback(request, networkCallback)
            }
            callback = networkCallback
        }.onFailure {
            logger.log("NetworkMonitor 註冊 NetworkCallback 失敗", it)
        }
    }

    private fun markDisconnected() {
        currentNetwork = null
        systemNetwork.value = SystemNetworkCheck.DISCONNECTED
        captivePortal.value = false
        transport.value = NetworkTransport.NONE
    }

    /** 啟動時先讀目前網路，避免在收到 onAvailable 前先閃一下離線。activeNetwork 需要 Android 6 */
    private fun seedCurrentNetwork() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            val network = connectivityManager.activeNetwork ?: return
            val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return
            if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return
            currentNetwork = network
            systemNetwork.value = SystemNetworkCheck.CONNECTED
            applyCapabilities(capabilities)
        }.onFailure {
            logger.log("NetworkMonitor 讀取目前網路失敗", it)
        }
    }

    private fun applyCapabilities(networkCapabilities: NetworkCapabilities?) {
        if (networkCapabilities == null) return
        transport.value = when {
            networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.WIFI
            networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransport.ETHERNET
            else -> NetworkTransport.OTHER
        }
        // 切到 Wi-Fi 時立即讀一次訊號，不等下一輪輪詢
        wifiRssi.value = if (transport.value == NetworkTransport.WIFI) readWifiRssi() else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            captivePortal.value =
                networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        }
    }

    /** 定時讀 Wi-Fi 訊號。用輪詢而非 onCapabilitiesChanged 的 signalStrength：後者要 Android 10 */
    private fun pollWifiRssi() {
        scope.launch {
            while (isActive) {
                wifiRssi.value = if (transport.value == NetworkTransport.WIFI) readWifiRssi() else null
                delay(WIFI_RSSI_POLL_INTERVAL_MILLIS)
            }
        }
    }

    /** 沒有 ACCESS_WIFI_STATE 權限時回傳 null（計畫書決策 14） */
    @Suppress("DEPRECATION")
    private fun readWifiRssi(): Int? {
        val granted = appContext.checkPermission(
            Manifest.permission.ACCESS_WIFI_STATE, Process.myPid(), Process.myUid()
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        return runCatching {
            wifiManager?.connectionInfo?.rssi?.takeIf { it > INVALID_RSSI && it <= MAX_VALID_RSSI }
        }.onFailure {
            logger.log("NetworkMonitor 讀取 Wi-Fi 訊號失敗", it)
        }.getOrNull()
    }

    /**
     * 總判斷改變時寫一行日誌；進入 CLOUD_UNREACHABLE 時自動探測一次（計畫書決策 12）。
     * 只在狀態改變時觸發，網路一直不通也不會重複探測。
     */
    private fun observeStateChange() {
        scope.launch {
            var lastState: NetworkHealthState? = null
            snapshot.collect {
                if (it.state == lastState) return@collect
                lastState = it.state
                val apiReason = _lastApiResult.value?.reason ?: "無"
                logger.log(
                    "NetworkHealth 總判斷：${it.state}（系統=${it.system}, 待驗證=${it.captivePortal}, " +
                        "$heartbeatLogName=${it.heartbeat}, API=${it.api}, API最後結果=$apiReason）",
                    null,
                )
                if (it.state == NetworkHealthState.CLOUD_UNREACHABLE && autoProbeJob?.isActive != true) {
                    autoProbeJob = scope.launch {
                        runCatching { probeNow() }.onFailure { e -> logger.log("NetworkMonitor 自動探測失敗", e) }
                    }
                }
            }
        }
    }

    private companion object {
        const val FRESH_CHECK_INTERVAL_MILLIS = 30_000L
        const val WIFI_RSSI_POLL_INTERVAL_MILLIS = 10_000L

        /** WifiManager 沒有連線時回傳的 RSSI */
        const val INVALID_RSSI = -127

        /** Wi-Fi 剛連上的瞬間曾回傳 -2 dBm（照護站 2026-11-30 實機），高於此值視為讀不到 */
        const val MAX_VALID_RSSI = -10
    }
}
