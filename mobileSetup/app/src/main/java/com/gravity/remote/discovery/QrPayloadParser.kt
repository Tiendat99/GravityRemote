package com.gravity.remote.discovery

import java.net.URI
import java.net.URLDecoder

data class ParsedPairingQr(
    val baseUrl: String,
    val pin: String?,
    val tailscaleUrl: String? = null,
)

object QrPayloadParser {
    fun parse(rawInput: String): ParsedPairingQr? {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return null

        val normalized = if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true)
        ) {
            raw
        } else if (raw.contains(":") && !raw.contains(" ")) {
            "http://$raw"
        } else {
            return null
        }

        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val port = if (uri.port in 1..65535) ":${uri.port}" else ""
        val baseUrl = "$scheme://$host$port"

        val params = uri.rawQuery
            ?.split("&")
            ?.mapNotNull { param ->
                val parts = param.split("=", limit = 2)
                if (parts.size == 2) {
                    parts[0].lowercase() to runCatching {
                        URLDecoder.decode(parts[1], "UTF-8")
                    }.getOrDefault(parts[1]).trim()
                } else null
            }
            ?.toMap()
            .orEmpty()

        val pin = params["pin"]?.takeIf { it.length == 6 && it.all { ch -> ch.isDigit() } }
        val ts = params["ts"]?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }?.trimEnd('/')

        return ParsedPairingQr(baseUrl = baseUrl, pin = pin, tailscaleUrl = ts)
    }

    fun isTailscaleIp(hostOrIp: String): Boolean {
        val parts = hostOrIp.trim().split(".")
        if (parts.size != 4) return false
        val o1 = parts[0].toIntOrNull() ?: return false
        val o2 = parts[1].toIntOrNull() ?: return false
        return o1 == 100 && o2 in 64..127
    }
}
