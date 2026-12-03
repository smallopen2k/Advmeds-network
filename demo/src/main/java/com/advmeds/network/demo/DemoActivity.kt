package com.advmeds.network.demo

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.advmeds.network.AdvmedsNetwork
import com.advmeds.network.NetworkLogger
import com.advmeds.network.core.config.ListSetting
import com.advmeds.network.core.config.NetworkConfig
import com.advmeds.network.monitor.CompanyApiInterceptor
import com.advmeds.network.monitor.NetworkMonitor
import com.advmeds.network.probe.ProbeReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 實機驗證用畫面：顯示持續監看的狀態與最近一次主動探測結果。
 * 日誌 tag 為 AdvmedsNetwork，可用 `adb logcat -s AdvmedsNetwork` 觀察。
 */
class DemoActivity : Activity() {

    private val scope = MainScope()

    private val logger = NetworkLogger { message, error -> Log.d(TAG, message, error) }

    private lateinit var monitor: NetworkMonitor
    private lateinit var apiClient: OkHttpClient
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        monitor = NetworkMonitor(this, logger = logger, heartbeatLogName = "SignalR")
        monitor.start()
        apiClient = OkHttpClient.Builder().addInterceptor(CompanyApiInterceptor(monitor)).build()

        output = TextView(this).apply { textSize = 14f }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            addView(button("主動探測一次") { scope.launch { monitor.probeNow() } })
            addView(button("心跳：連上") { monitor.reportHeartbeat(true) })
            addView(button("心跳：斷線") { monitor.reportHeartbeat(false) })
            addView(button("呼叫公司 API 一次") { callCompanyApi() })
            addView(button("設定：切換公司主機（預設 ⇄ 只用 example.com）") { toggleConfig() })
            addView(output)
        }
        setContentView(ScrollView(this).apply { addView(root) })

        scope.launch {
            monitor.snapshot.combine(monitor.lastProbe) { snapshot, probe -> snapshot to probe }
                .collect { (snapshot, probe) ->
                    output.text = buildString {
                        appendLine("Library ${AdvmedsNetwork.VERSION}")
                        appendLine("公司主機：${monitor.config.resolvedCompanyHosts}")
                        appendLine()
                        appendLine("【持續監看】${time()}")
                        appendLine("總判斷：${snapshot.state}")
                        appendLine("圖示：${snapshot.indicator}")
                        appendLine("系統網路：${snapshot.system}　類型：${snapshot.transport}　RSSI：${snapshot.wifiRssi}")
                        appendLine("待驗證：${snapshot.captivePortal}")
                        appendLine("心跳：${snapshot.heartbeat}　API：${snapshot.api}")
                        appendLine("API 最後結果：${monitor.lastApiResult.value?.let { "${it.success} ${it.reason}" } ?: "無"}")
                        appendLine()
                        append(probe?.let { describe(it) } ?: "【主動探測】尚未執行")
                    }
                }
        }
    }

    override fun onDestroy() {
        monitor.stop()
        scope.cancel()
        super.onDestroy()
    }

    private fun callCompanyApi() {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val request = Request.Builder().url("https://mphr-api.docloop.pro/").build()
                    apiClient.newCall(request).execute().close()
                }.onFailure { Log.d(TAG, "呼叫公司 API 失敗", it) }
            }
        }
    }

    /** 驗證 updateConfig：切到 example.com 後，呼叫公司 API 應被忽略，主動探測改打 example.com */
    private fun toggleConfig() {
        val useDefault = monitor.config.resolvedCompanyHosts != NetworkConfig.DEFAULT_COMPANY_HOSTS
        monitor.updateConfig(
            if (useDefault) {
                NetworkConfig()
            } else {
                NetworkConfig(
                    companyHosts = ListSetting.Only(listOf("example.com")),
                    companyProbeUrls = ListSetting.Only(listOf("https://example.com/")),
                )
            }
        )
    }

    private fun describe(report: ProbeReport) = buildString {
        appendLine("【主動探測】")
        appendLine("結論：${report.verdict?.let { "${it.code} ${it.name}" } ?: "未發現問題"}　公開碼：${report.standardErrorCode ?: "-"}")
        appendLine("連得到公司：${report.companyReachable}")
        appendLine("公司：${report.company?.status} ${report.company?.httpCode ?: ""}")
        appendLine("外網：${report.external?.status} ${report.external?.httpCode ?: ""}")
        appendLine("讀時間：${report.serverTime?.status} ${report.serverTime?.httpCode ?: ""}")
        appendLine("時鐘差：${report.clockSkewMillis?.let { "${it / 1000} 秒" } ?: "讀不到"}")
        appendLine("白名單：${report.allowlist}（${report.companyResolvedIps.joinToString()}）")
        appendLine("IP：${report.network.ipAddress}　閘道：${report.network.gateway}")
        append("DNS：${report.network.dnsServers.joinToString()}")
    }

    private fun button(text: String, onClick: () -> Unit) =
        Button(this).apply {
            this.text = text
            setOnClickListener { onClick() }
        }

    private fun time() = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

    private companion object {
        const val TAG = "AdvmedsNetwork"
    }
}
