package com.advmeds.network.monitor

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * 加到使用端的 OkHttpClient，記錄公司主機請求是否連得到，交給 [NetworkMonitor]。
 *
 * 只記錄、不改變原本的回應與例外。記錄函式內部已包 runCatching，不會影響原本的請求。
 * 來源：照護站 OkHttpLoggingInterceptor 中呼叫 CloudApiHealthProbe 的那段（efa20c07）。
 *
 * 使用：`OkHttpClient.Builder().addInterceptor(CompanyApiInterceptor(monitor))`
 */
class CompanyApiInterceptor(private val monitor: NetworkMonitor) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            val isCanceled = runCatching { chain.call().isCanceled() }.getOrDefault(false)
            monitor.recordApiFailure(request.url.host, e, isCanceled)
            throw e
        }
        monitor.recordApiResponse(request.url.host, response.code, response.header("Content-Type"))
        return response
    }
}
