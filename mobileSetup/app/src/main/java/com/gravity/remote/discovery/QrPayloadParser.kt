package com.gravity.remote.discovery

import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class ParsedPairingQr(
    val baseUrl: String,
    val pin: String?,
    val tailscaleUrl: String? = null,
    val isPairV2: Boolean = false,
    val pcNodeId: String? = null,
    val otptSecretB64: String? = null,
    val expiresAtUnix: Long? = null,
    val customRelayUrl: String? = null,
    val pcName: String? = null,
) {
    fun isExpired(nowUnixSeconds: Long = System.currentTimeMillis() / 1000L): Boolean =
        expiresAtUnix != null && nowUnixSeconds >= expiresAtUnix

    fun decodeOtptSecretBytes(): ByteArray? {
        val raw = otptSecretB64?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { Base64.getUrlDecoder().decode(raw) }
            .getOrNull()
            ?.takeIf { it.size == 32 }
    }
}

object QrPayloadParser {
    private const val SAS_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun parse(rawInput: String): ParsedPairingQr? {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return null

        if (raw.startsWith("gravity://pair/v2", ignoreCase = true)) {
            return parsePairV2(raw)
        }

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

        val params = parseQueryParams(uri.rawQuery)
        val pin = params["pin"]?.takeIf { it.length == 6 && it.all { ch -> ch.isDigit() } }
        val ts = params["ts"]?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }?.trimEnd('/')

        return ParsedPairingQr(baseUrl = baseUrl, pin = pin, tailscaleUrl = ts)
    }

    private fun parsePairV2(raw: String): ParsedPairingQr? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (!uri.scheme.equals("gravity", ignoreCase = true)) return null
        if (!uri.host.equals("pair", ignoreCase = true)) return null
        if (!uri.path.equals("/v2", ignoreCase = true)) return null

        val params = parseQueryParams(uri.rawQuery)
        val nid = params["nid"]?.takeIf { it.length in 16..128 && it.all { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '-' } }
            ?: return null
        val sec = params["sec"]?.takeIf { it.isNotBlank() } ?: return null
        val secBytes = runCatching { Base64.getUrlDecoder().decode(sec) }.getOrNull()
        if (secBytes == null || secBytes.size != 32) return null

        val exp = params["exp"]?.toLongOrNull()?.takeIf { it > 0L } ?: return null
        val lan = params["lan"]?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }?.trimEnd('/')
        val relay = params["relay"]?.takeIf {
            it.startsWith("https://", ignoreCase = true)
        }?.trimEnd('/')
        val pcName = params["name"]?.takeIf { it.isNotBlank() }

        return ParsedPairingQr(
            baseUrl = lan.orEmpty(),
            pin = null,
            tailscaleUrl = null,
            isPairV2 = true,
            pcNodeId = nid,
            otptSecretB64 = sec,
            expiresAtUnix = exp,
            customRelayUrl = relay,
            pcName = pcName,
        )
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> =
        rawQuery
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

    /**
     * Computes `HMAC-SHA256(secret, pcNodeId || mobileNodeId || "pair-v2")` lowercase hex,
     * matching Rust `AuthManager::compute_pair_v2_proof` byte-for-byte.
     */
    fun computePairV2Proof(secret: ByteArray, pcNodeId: String, mobileNodeId: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        mac.update(pcNodeId.toByteArray(Charsets.UTF_8))
        mac.update(mobileNodeId.toByteArray(Charsets.UTF_8))
        mac.update("pair-v2".toByteArray(Charsets.UTF_8))
        return mac.doFinal().joinToString("") { "%02x".format(it) }
    }

    /**
     * Computes deterministic 6-character SAS (`XXX-XXX`) from `SHA-256(secret || pcNodeId || mobileNodeId)`,
     * matching Rust `AuthManager::compute_pair_v2_sas` byte-for-byte.
     */
    fun computePairV2Sas(secret: ByteArray, pcNodeId: String, mobileNodeId: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(secret)
        md.update(pcNodeId.toByteArray(Charsets.UTF_8))
        md.update(mobileNodeId.toByteArray(Charsets.UTF_8))
        val digest = md.digest()
        val chars = CharArray(6) { i ->
            SAS_ALPHABET[digest[i].toInt() and 0x1F]
        }
        return "${String(chars, 0, 3)}-${String(chars, 3, 3)}"
    }

    fun isTailscaleIp(hostOrIp: String): Boolean {
        val parts = hostOrIp.trim().split(".")
        if (parts.size != 4) return false
        val o1 = parts[0].toIntOrNull() ?: return false
        val o2 = parts[1].toIntOrNull() ?: return false
        return o1 == 100 && o2 in 64..127
    }
}
