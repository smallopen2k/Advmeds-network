package com.advmeds.network

/**
 * 公司共用網路偵測 Library。
 *
 * 規劃見 docs/plans/2026-12-03_公司共用網路偵測Library規劃.md。
 * - core：純 Kotlin 判斷核心，不可引用 android.* 類別。
 * - monitor、probe：Android 層（第二階段）。
 */
object AdvmedsNetwork {
    /** 與 gradle.properties 的 LIBRARY_VERSION_NAME 保持一致 */
    const val VERSION = "0.2.0"
}
