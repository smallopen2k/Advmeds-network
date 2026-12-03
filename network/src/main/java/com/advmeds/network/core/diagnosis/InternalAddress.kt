package com.advmeds.network.core.diagnosis

import java.net.Inet6Address
import java.net.InetAddress

/**
 * 判斷服務是否位於醫院內網。這類醫院可能完全不能連外網，連不到外部主機不代表故障。
 * 來源：mWall_Launcher core/diagnosis/InternalAddress.kt（e294dffe）。內容不變。
 */
object InternalAddress {

    private val internalSuffixes =
        listOf(".local", ".lan", ".internal", ".intranet", ".localdomain", ".home.arpa")

    /**
     * @param resolved 主機名稱解析出的位址；解析失敗時為空清單
     */
    fun isInternalService(host: String, resolved: List<InetAddress>): Boolean =
        if (resolved.isNotEmpty()) resolved.all { isPrivate(it) } else looksInternal(host)

    private fun looksInternal(host: String): Boolean {
        if (host.isEmpty() || host.contains(':')) return false

        // 沒有點的名稱只對本地 DNS 有意義
        return !host.contains('.') || internalSuffixes.any { host.endsWith(it, ignoreCase = true) }
    }

    private fun isPrivate(address: InetAddress): Boolean {
        // IPv6 唯一本地位址 fc00::/7
        val uniqueLocal =
            address is Inet6Address && (address.address[0].toInt() and 0xfe) == 0xfc

        return uniqueLocal || address.isSiteLocalAddress ||
                address.isLoopbackAddress || address.isLinkLocalAddress
    }
}
