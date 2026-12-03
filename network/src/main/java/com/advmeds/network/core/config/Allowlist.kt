package com.advmeds.network.core.config

/** 公司主機的 DNS 解析結果與白名單 IP 的比對 */
enum class AllowlistMatch {
    /** 解析到的 IP 全部在白名單內 */
    ALL_ALLOWED,

    /** 部分 IP 不在白名單內：只放行白名單的醫院，連到這些 IP 時會被擋 */
    SOME_NOT_ALLOWED,

    /** 全部 IP 都不在白名單內：雲端可能換了 IP，或 DNS 被導向別處 */
    NONE_ALLOWED,

    /** 沒有解析結果 */
    UNRESOLVED,
}

/**
 * @param resolvedIps 公司主機解析出的 IP 字串（例如 InetAddress.hostAddress）
 * @param allowlistIps 白名單 IP，通常為 [NetworkConfig.resolvedAllowlistIps]
 */
fun matchAllowlist(resolvedIps: List<String>, allowlistIps: List<String>): AllowlistMatch {
    if (resolvedIps.isEmpty()) return AllowlistMatch.UNRESOLVED
    val allowed = resolvedIps.count { it in allowlistIps }
    return when (allowed) {
        resolvedIps.size -> AllowlistMatch.ALL_ALLOWED
        0 -> AllowlistMatch.NONE_ALLOWED
        else -> AllowlistMatch.SOME_NOT_ALLOWED
    }
}
