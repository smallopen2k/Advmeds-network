package com.advmeds.network

/**
 * 日誌輸出，由使用端接到自己的日誌系統（例如 Timber）。Library 不依賴任何日誌套件。
 *
 * 只在狀態改變或探測完成時呼叫，不會逐筆請求寫入，避免網路不穩時日誌暴量。
 */
fun interface NetworkLogger {
    fun log(message: String, error: Throwable?)

    companion object {
        /** 不輸出 */
        val NONE = NetworkLogger { _, _ -> }
    }
}
