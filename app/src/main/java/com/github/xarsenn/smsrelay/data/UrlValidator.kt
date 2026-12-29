package com.github.xarsenn.smsrelay.data

import java.net.URI

/** 纯 JVM 的输入校验：在保存通道前拦下非法 URL / 端口，避免运行时才抛异常。 */
object UrlValidator {
    /** 仅接受带合法主机、端口在 1..65535 的 http(s) 绝对地址。 */
    fun isHttpUrl(value: String): Boolean = runCatching {
        val uri = URI(value.trim())
        val scheme = uri.scheme?.lowercase()
        val port = uri.port
        (scheme == "http" || scheme == "https") &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo.isNullOrEmpty() &&
            (port == -1 || port in 1..65535)
    }.getOrDefault(false)

    /** 返回 1..65535 之间的端口，非法输入返回 null。 */
    fun validPort(value: String?): Int? = value?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }
}
