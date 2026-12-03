package com.advmeds.network.probe

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import com.advmeds.network.NetworkLogger
import com.advmeds.network.core.config.AllowlistMatch
import com.advmeds.network.core.config.NetworkConfig
import com.advmeds.network.core.config.matchAllowlist
import com.advmeds.network.core.diagnosis.DiagnosisInput
import com.advmeds.network.core.diagnosis.InternalAddress
import com.advmeds.network.core.diagnosis.PageFailure
import com.advmeds.network.core.diagnosis.ProbeClassifier
import com.advmeds.network.core.diagnosis.ProbeResult
import com.advmeds.network.core.diagnosis.ProbeVerdict
import com.advmeds.network.core.diagnosis.StandardErrorCode
import com.advmeds.network.core.diagnosis.Verdict
import com.advmeds.network.core.health.NetworkTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** 裝置目前的網路設定 */
data class NetworkSnapshot(
    val hasNetwork: Boolean,
    /** 沒有網路時，為最後一次使用的網路類型（若有記錄） */
    val transport: NetworkTransport? = null,
    val captivePortal: Boolean = false,
    val ipAddress: String? = null,
    val gateway: String? = null,
    val dnsServers: List<String> = emptyList(),
)

/** 一次主動探測的完整結果 */
data class ProbeReport(
    val network: NetworkSnapshot,
    /** 公司探測網址中最好的結果；沒有設定網址時為 null */
    val company: ProbeResult? = null,
    /** 外網探測結果，只當附帶資訊 */
    val external: ProbeResult? = null,
    /** 使用端指定的服務網址結果；未指定時為 null，判斷時以 [company] 代替 */
    val service: ProbeResult? = null,
    val serverTime: ProbeResult? = null,
    val serviceIsInternal: Boolean = false,
    /** 裝置時間減伺服器時間；讀不到時為 null */
    val clockSkewMillis: Long? = null,
    /** 公司主機解析出的 IP */
    val companyResolvedIps: List<String> = emptyList(),
    /** 白名單比對；沒有設定白名單時為 null */
    val allowlist: AllowlistMatch? = null,
    /** 診斷結論；null 代表未發現問題 */
    val verdict: Verdict? = null,
    /** 公開錯誤碼（Chromium 名稱或 HTTP 狀態） */
    val standardErrorCode: String? = null,
) {
    /** 連得到公司（計畫書決策 6：這是唯一的正常／異常標準） */
    val companyReachable: Boolean get() = (service ?: company)?.isReachable == true
}

/**
 * 主動探測：同時請求公司、外網、讀時間網址，並讀取裝置網路設定。
 *
 * 來源：mWall_Launcher core/diagnosis/NetworkDiagnostics.kt（e294dffe）。差異：
 * - 網址改由 [NetworkConfig] 提供，每類可設定多個網址。
 * - 讀時間改用公司的 HTTP 網址（只放行公司 IP 的醫院也讀得到），不用 gstatic。
 * - 時鐘差在每個回應到達時計算，不再多個協程同時寫同一個 Map。
 * - 支援 Android 5.1（minSdk 22）：沒有 activeNetwork 時改從 allNetworks 找。
 * - 新增白名單 IP 比對。
 *
 * @param baseClient 使用端的 OkHttpClient 只用來共用連線池與執行緒，攔截器會被移除
 */
class ActiveProber(
    context: Context,
    config: NetworkConfig = NetworkConfig(),
    baseClient: OkHttpClient? = null,
    private val logger: NetworkLogger = NetworkLogger.NONE,
) {

    /** 目前使用的設定；由 [com.advmeds.network.monitor.NetworkMonitor.updateConfig] 更新，下一次探測生效 */
    @Volatile
    var config: NetworkConfig = config
        internal set

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val client = (baseClient?.newBuilder() ?: OkHttpClient.Builder())
        .apply {
            interceptors().clear()
            networkInterceptors().clear()
        }
        .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    /** 外網與讀時間網址不跟隨轉址：被轉到登入頁、封鎖頁就是被攔截 */
    private val noRedirectClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /**
     * 記住目前的網路類型。網路線拔掉或 AP 不見後，系統就無法告訴我們原本用哪一種。
     */
    fun rememberTransport() {
        val transport = runCatching { currentNetwork()?.second }.getOrNull() ?: return
        preferences.edit().putString(KEY_LAST_TRANSPORT, transport.name).apply()
    }

    fun readNetwork(): NetworkSnapshot {
        val (network, transport) = runCatching { currentNetwork() }.getOrNull()
            ?: return NetworkSnapshot(hasNetwork = false, transport = lastTransport())

        preferences.edit().putString(KEY_LAST_TRANSPORT, transport.name).apply()

        val capabilities = runCatching { connectivityManager.getNetworkCapabilities(network) }.getOrNull()
        val link: LinkProperties? = runCatching { connectivityManager.getLinkProperties(network) }.getOrNull()

        val addresses = link?.linkAddresses?.map { it.address }.orEmpty()
            .filterNot { it.isLoopbackAddress }
        val address: InetAddress? = addresses.firstOrNull { it is Inet4Address }
            ?: addresses.firstOrNull { !it.isLinkLocalAddress }

        val gateways = link?.routes.orEmpty().filter { it.isDefaultRoute }.mapNotNull { it.gateway }
        val gateway = gateways.firstOrNull { it is Inet4Address } ?: gateways.firstOrNull()

        val captivePortal = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true

        return NetworkSnapshot(
            hasNetwork = true,
            transport = transport,
            captivePortal = captivePortal,
            ipAddress = address?.hostAddress,
            gateway = gateway?.hostAddress,
            dnsServers = link?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty(),
        )
    }

    /**
     * 同時執行所有探測。
     *
     * @param serviceUrl 使用端實際要用的網址（例如 mWall 的網頁）；不給時以公司探測結果判斷
     * @param pageFailure WebView 回報的頁面錯誤（mWall 用）；主動探測時通常為 null
     * @param hasFailedResources 頁面是否有資源載入失敗（mWall 用）
     */
    suspend fun check(
        serviceUrl: String? = null,
        pageFailure: PageFailure? = null,
        hasFailedResources: Boolean = false,
    ): ProbeReport {
        val network = readNetwork()
        if (!network.hasNetwork) {
            val input = DiagnosisInput(hasNetwork = false)
            val verdict = ProbeVerdict.judge(input)
            return ProbeReport(
                network = network,
                verdict = verdict,
                standardErrorCode = verdict?.let { StandardErrorCode.of(it, pageFailure, null, null, emptyList()) },
            ).also { log(it) }
        }

        // 只取一次：探測中途 updateConfig 時，同一份報告仍用同一份設定
        val cfg = config
        val report = coroutineScope {
            val company = async { probeAll(cfg.resolvedCompanyProbeUrls, expectedCode = null, followRedirects = true) }
            val external = async { probeAll(cfg.resolvedExternalProbeUrls, expectedCode = 204, followRedirects = false) }
            val serverTime = async { probeAll(cfg.resolvedServerTimeUrls, expectedCode = null, followRedirects = false) }
            val service = async { serviceUrl?.let { probe(it, expectedCode = null, followRedirects = true) } }
            val internal = async { serviceUrl?.let { isInternal(it) } ?: false }
            val resolvedIps = async { resolveCompanyIps(cfg) }

            val companyResults = company.await()
            val externalResults = external.await()
            val serverTimeResults = serverTime.await()
            val serviceResult = service.await()

            // 只信任公開主機的時鐘；醫院內的服務主機本身時間可能就是錯的
            val skew = (serverTimeResults + externalResults + companyResults)
                .firstOrNull { it.result.isReachable && it.skewMillis != null }?.skewMillis

            val bestCompany = ProbeVerdict.bestOf(companyResults.map { it.result })
            val bestExternal = ProbeVerdict.bestOf(externalResults.map { it.result })
            val serviceProbe = serviceResult?.result
            val ips = resolvedIps.await()
            val allowlistIps = cfg.resolvedAllowlistIps

            val input = DiagnosisInput(
                hasNetwork = true,
                captivePortal = network.captivePortal,
                clockSkewMillis = skew,
                external = bestExternal,
                company = bestCompany,
                service = serviceProbe ?: bestCompany,
                serviceIsInternal = internal.await(),
                pageFailure = pageFailure,
                hasFailedResources = hasFailedResources,
            )
            val verdict = ProbeVerdict.judge(input)

            ProbeReport(
                network = network,
                company = bestCompany,
                external = bestExternal,
                service = serviceProbe,
                serverTime = ProbeVerdict.bestOf(serverTimeResults.map { it.result }),
                serviceIsInternal = input.serviceIsInternal,
                clockSkewMillis = skew,
                companyResolvedIps = ips,
                allowlist = if (allowlistIps.isEmpty()) null else matchAllowlist(ips, allowlistIps),
                verdict = verdict,
                standardErrorCode = verdict?.let {
                    StandardErrorCode.of(it, pageFailure, input.service, pageFailure as? PageFailure.Certificate, emptyList())
                },
            )
        }
        log(report)
        return report
    }

    /** 請求一個網址一次。憑證照系統規則檢查 */
    suspend fun probe(url: String, expectedCode: Int? = null, followRedirects: Boolean = true): TimedProbe =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Cache-Control", "no-cache")
                    .build()
                val caller = if (followRedirects) client else noRedirectClient

                caller.newCall(request).execute().use { response ->
                    val receivedAt = System.currentTimeMillis()
                    val serverTime = ProbeClassifier.serverTimeMillis(
                        response.headers.getDate("Date")?.time,
                        response.header("Age")?.toLongOrNull(),
                    )
                    TimedProbe(
                        result = ProbeResult(
                            status = ProbeClassifier.classifyResponse(response.code, expectedCode),
                            httpCode = response.code,
                            serverTimeMillis = serverTime,
                        ),
                        skewMillis = serverTime?.let { receivedAt - it },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TimedProbe(ProbeResult(ProbeClassifier.classifyFailure(e)), skewMillis = null)
            }
        }

    private suspend fun probeAll(urls: List<String>, expectedCode: Int?, followRedirects: Boolean): List<TimedProbe> =
        coroutineScope { urls.map { async { probe(it, expectedCode, followRedirects) } }.awaitAll() }

    private suspend fun isInternal(url: String): Boolean = withContext(Dispatchers.IO) {
        val host = Uri.parse(url).host.orEmpty()
        val resolved = if (host.isEmpty()) emptyList()
        else runCatching { InetAddress.getAllByName(host).toList() }.getOrDefault(emptyList())

        InternalAddress.isInternalService(host, resolved)
    }

    private suspend fun resolveCompanyIps(cfg: NetworkConfig): List<String> = withContext(Dispatchers.IO) {
        cfg.resolvedCompanyHosts.flatMap { host ->
            runCatching { InetAddress.getAllByName(host).mapNotNull { it.hostAddress } }.getOrDefault(emptyList())
        }.distinct()
    }

    /**
     * 目前使用中的網路與類型。
     * Android 6 以上用 activeNetwork；Android 5.1 沒有此 API，改從 allNetworks 找與 activeNetworkInfo 相同類型且已連線的網路。
     */
    @Suppress("DEPRECATION")
    private fun currentNetwork(): Pair<Network, NetworkTransport>? {
        val network: Network = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            connectivityManager.activeNetwork ?: return null
        } else {
            val active = connectivityManager.activeNetworkInfo?.takeIf { it.isConnected } ?: return null
            connectivityManager.allNetworks.firstOrNull { candidate ->
                val info = connectivityManager.getNetworkInfo(candidate)
                info != null && info.isConnected && info.type == active.type
            } ?: return null
        }
        val capabilities = connectivityManager.getNetworkCapabilities(network)
        return network to transportOf(capabilities)
    }

    private fun transportOf(capabilities: NetworkCapabilities?): NetworkTransport = when {
        capabilities == null -> NetworkTransport.OTHER
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.WIFI
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransport.ETHERNET
        else -> NetworkTransport.OTHER
    }

    private fun lastTransport(): NetworkTransport? =
        preferences.getString(KEY_LAST_TRANSPORT, null)
            ?.let { name -> NetworkTransport.values().firstOrNull { it.name == name } }

    private fun log(report: ProbeReport) {
        logger.log(
            "NetworkProbe 結論=${report.verdict?.code ?: "未發現問題"}（${report.standardErrorCode ?: "-"}）" +
                " 公司=${report.company?.status}/${report.company?.httpCode}" +
                " 外網=${report.external?.status}" +
                " 服務=${report.service?.status}" +
                " 時鐘差=${report.clockSkewMillis}" +
                " 白名單=${report.allowlist}（${report.companyResolvedIps.joinToString()}）" +
                " 網路=${report.network.transport} IP=${report.network.ipAddress}" +
                " 閘道=${report.network.gateway} DNS=${report.network.dnsServers.joinToString()}",
            null,
        )
    }

    private companion object {
        const val TIMEOUT_SECONDS = 8L
        const val PREFERENCES_NAME = "advmeds_network_probe"
        const val KEY_LAST_TRANSPORT = "last_transport"
    }
}

/** 一次請求的結果，加上回應到達時算出的時鐘差 */
data class TimedProbe(
    val result: ProbeResult,
    /** 裝置時間減伺服器時間；沒有 Date 標頭時為 null */
    val skewMillis: Long?,
)
