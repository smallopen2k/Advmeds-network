package com.advmeds.network.core.config

/**
 * 清單類設定的統一規則（計畫書決策 7）：
 * - 沒給參數：[UseDefault]，使用 Library 的預設清單。
 * - 給參數：[DefaultPlus] 預設清單再加上自訂項目，或 [Only] 只用自訂項目。
 */
sealed class ListSetting<out T> {

    /** 使用預設清單 */
    object UseDefault : ListSetting<Nothing>()

    /** 預設清單＋自訂項目（重複的項目只留一個） */
    data class DefaultPlus<T>(val extra: List<T>) : ListSetting<T>()

    /** 只用自訂項目；傳入空清單代表此項目完全不使用 */
    data class Only<T>(val items: List<T>) : ListSetting<T>()

    fun resolve(defaults: List<@UnsafeVariance T>): List<T> = when (this) {
        UseDefault -> defaults
        is DefaultPlus -> (defaults + extra).distinct()
        is Only -> items
    }
}
