package com.gravity.remote.tunnel

import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

data class NativeProxyEndpoint(
    val port: Int,
    val localSecretHex: String,
    val pcNodeId: String,
) {
    val baseUrl: String get() = "http://127.0.0.1:$port"
}

data class NativePeerStatus(
    val nodeId: String,
    val connected: Boolean,
    val transportKind: String,
    val rttMs: Long? = null,
    val relayUrl: String? = null,
    val lastError: String? = null,
)

data class NativePairHelloResult(
    val status: String,
    val challengeId: String,
    val sas: String,
)

data class NativePairPollResult(
    val status: String,
    val sas: String,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val expiresAt: String? = null,
    val tokenId: String? = null,
    val scopes: List<String> = emptyList(),
)

/**
 * Abstraction over `GravityTunnelBridge` so transport failover and Pair v2 orchestration
 * remain unit-testable even when `libgravity_tunnel.so` is absent (`-SkipNativeBuild`).
 */
interface TunnelBridgeBackend {
    fun isNativeAvailable(): Boolean
    fun start(seed32: ByteArray, customRelayUrl: String? = null): String?
    fun stop()
    fun mobileNodeId(): String?
    fun pairHello(
        pcNodeId: String,
        proofHex: String,
        deviceName: String,
        directAddrs: List<String> = emptyList(),
        relayUrl: String? = null,
    ): NativePairHelloResult?
    fun pairPoll(
        pcNodeId: String,
        challengeId: String,
        directAddrs: List<String> = emptyList(),
        relayUrl: String? = null,
    ): NativePairPollResult?
    fun openLocalProxyForPc(
        pcNodeId: String,
        directAddrs: List<String> = emptyList(),
        relayUrl: String? = null,
    ): NativeProxyEndpoint?
    fun closeLocalProxy(pcNodeId: String)
    fun getPeerStatus(pcNodeId: String): NativePeerStatus?
    fun notifyNetworkChanged()
}

/**
 * Runtime wrapper over UniFFI-generated `uniffi.gravity_tunnel.GravityTunnelBridge`.
 * Gracefully degrades when built locally with `-SkipNativeBuild` (no `libgravity_tunnel.so`),
 * and delegates directly to Embedded Iroh when packaged in CI / full native builds.
 */
object NativeTunnelBridge : TunnelBridgeBackend {
    const val LOCAL_SECRET_HEADER = "X-Gravity-Local-Secret"
    private const val UNIFFI_CLASS = "uniffi.gravity_tunnel.GravityTunnelBridge"

    @Volatile
    private var bridgeInstance: Any? = null
    private val activePortsByNodeId = ConcurrentHashMap<String, Int>()

    val backend: TunnelBridgeBackend get() = this

    override fun isNativeAvailable(): Boolean = runCatching {
        System.loadLibrary("gravity_tunnel")
        Class.forName(UNIFFI_CLASS)
        true
    }.getOrDefault(false)

    private fun ensureBridge(): Any? {
        bridgeInstance?.let { return it }
        return synchronized(this) {
            bridgeInstance?.let { return it }
            runCatching {
                System.loadLibrary("gravity_tunnel")
                val cls = Class.forName(UNIFFI_CLASS)
                cls.getDeclaredConstructor().newInstance().also { bridgeInstance = it }
            }.getOrNull()
        }
    }

    override fun start(seed32: ByteArray, customRelayUrl: String?): String? {
        require(seed32.size == 32) { "Ed25519 seed must be 32 bytes" }
        val inst = ensureBridge() ?: return null
        return runCatching {
            val m = inst.javaClass.getMethod("start", ByteArray::class.java, String::class.java)
            m.invoke(inst, seed32, customRelayUrl) as? String
        }.getOrNull()
    }

    override fun stop() {
        activePortsByNodeId.values.forEach { LocalProxySecretRegistry.unregister(it) }
        activePortsByNodeId.clear()
        val inst = bridgeInstance ?: return
        runCatching {
            inst.javaClass.getMethod("stop").invoke(inst)
        }
    }

    override fun mobileNodeId(): String? {
        val inst = bridgeInstance ?: return null
        return runCatching {
            inst.javaClass.getMethod("mobileNodeId").invoke(inst) as? String
        }.getOrNull()
    }

    override fun pairHello(
        pcNodeId: String,
        proofHex: String,
        deviceName: String,
        directAddrs: List<String>,
        relayUrl: String?,
    ): NativePairHelloResult? {
        val inst = ensureBridge() ?: return null
        val m = inst.javaClass.getMethod(
            "pairHello",
            String::class.java,
            String::class.java,
            String::class.java,
            List::class.java,
            String::class.java,
        )
        val res = m.invoke(inst, pcNodeId, proofHex, deviceName, directAddrs, relayUrl) ?: return null
        return NativePairHelloResult(
            status = readStringProp(res, "status", "getStatus"),
            challengeId = readStringProp(res, "challengeId", "getChallengeId"),
            sas = readStringProp(res, "sas", "getSas"),
        )
    }

    override fun pairPoll(
        pcNodeId: String,
        challengeId: String,
        directAddrs: List<String>,
        relayUrl: String?,
    ): NativePairPollResult? {
        val inst = ensureBridge() ?: return null
        val m = inst.javaClass.getMethod(
            "pairPoll",
            String::class.java,
            String::class.java,
            List::class.java,
            String::class.java,
        )
        val res = m.invoke(inst, pcNodeId, challengeId, directAddrs, relayUrl) ?: return null
        return NativePairPollResult(
            status = readStringProp(res, "status", "getStatus"),
            sas = readStringProp(res, "sas", "getSas"),
            accessToken = readNullableStringProp(res, "accessToken", "getAccessToken"),
            refreshToken = readNullableStringProp(res, "refreshToken", "getRefreshToken"),
            expiresAt = readNullableStringProp(res, "expiresAt", "getExpiresAt"),
            tokenId = readNullableStringProp(res, "tokenId", "getTokenId"),
            scopes = readStringListProp(res, "scopes", "getScopes"),
        )
    }

    override fun openLocalProxyForPc(
        pcNodeId: String,
        directAddrs: List<String>,
        relayUrl: String?,
    ): NativeProxyEndpoint? {
        val inst = ensureBridge() ?: return null
        val info = runCatching {
            val m = inst.javaClass.getMethod(
                "openLocalProxyForPc",
                String::class.java,
                List::class.java,
                String::class.java,
            )
            m.invoke(inst, pcNodeId, directAddrs, relayUrl)
        }.getOrNull() ?: return null
        val port = readIntU16Prop(info, "port", "getPort") ?: return null
        val sec = readStringProp(info, "localSecretHex", "getLocalSecretHex")
        val nid = readStringProp(info, "pcNodeId", "getPcNodeId").ifBlank { pcNodeId }
        if (sec.isBlank() || port !in 1..65535) return null

        val key = nid.trim().lowercase()
        activePortsByNodeId.put(key, port)?.let { prevPort ->
            if (prevPort != port) LocalProxySecretRegistry.unregister(prevPort)
        }
        LocalProxySecretRegistry.register(port, sec)
        return NativeProxyEndpoint(port = port, localSecretHex = sec, pcNodeId = nid)
    }

    override fun closeLocalProxy(pcNodeId: String) {
        val key = pcNodeId.trim().lowercase()
        activePortsByNodeId.remove(key)?.let { LocalProxySecretRegistry.unregister(it) }
        val inst = bridgeInstance ?: return
        runCatching {
            inst.javaClass.getMethod("closeLocalProxy", String::class.java).invoke(inst, pcNodeId)
        }
    }

    override fun getPeerStatus(pcNodeId: String): NativePeerStatus? {
        val inst = bridgeInstance ?: return null
        val st = runCatching {
            inst.javaClass.getMethod("getPeerStatus", String::class.java).invoke(inst, pcNodeId)
        }.getOrNull() ?: return null
        return NativePeerStatus(
            nodeId = readStringProp(st, "nodeId", "getNodeId").ifBlank { pcNodeId },
            connected = readBooleanProp(st, "connected", "getConnected"),
            transportKind = readEnumNameProp(st, "transport", "getTransport"),
            rttMs = readNullableLongProp(st, "rttMs", "getRttMs"),
            relayUrl = readNullableStringProp(st, "relayUrl", "getRelayUrl"),
            lastError = readNullableStringProp(st, "lastError", "getLastError"),
        )
    }

    override fun notifyNetworkChanged() {
        val inst = bridgeInstance ?: return
        runCatching {
            inst.javaClass.getMethod("notifyNetworkChanged").invoke(inst)
        }
    }

    private fun readRawProp(target: Any, fieldName: String, getterName: String): Any? {
        val cls = target.javaClass
        val field: Field? = runCatching { cls.getDeclaredField(fieldName) }.getOrNull()
        if (field != null) {
            field.isAccessible = true
            return runCatching { field.get(target) }.getOrNull()
        }
        val method = cls.methods.firstOrNull {
            it.parameterCount == 0 && (it.name == getterName || it.name.startsWith("$getterName-"))
        } ?: return null
        return runCatching { method.invoke(target) }.getOrNull()
    }

    private fun readStringProp(target: Any, fieldName: String, getterName: String): String =
        readRawProp(target, fieldName, getterName) as? String ?: ""

    private fun readNullableStringProp(target: Any, fieldName: String, getterName: String): String? =
        readRawProp(target, fieldName, getterName) as? String

    private fun readBooleanProp(target: Any, fieldName: String, getterName: String): Boolean =
        readRawProp(target, fieldName, getterName) as? Boolean ?: false

    private fun readIntU16Prop(target: Any, fieldName: String, getterName: String): Int? =
        when (val raw = readRawProp(target, fieldName, getterName)) {
            is UShort -> raw.toInt()
            is Short -> raw.toInt() and 0xFFFF
            is Number -> raw.toInt() and 0xFFFF
            else -> null
        }

    private fun readNullableLongProp(target: Any, fieldName: String, getterName: String): Long? =
        when (val raw = readRawProp(target, fieldName, getterName)) {
            is ULong -> raw.toLong()
            is Number -> raw.toLong()
            else -> null
        }

    private fun readEnumNameProp(target: Any, fieldName: String, getterName: String): String {
        val raw = readRawProp(target, fieldName, getterName) ?: return "Disconnected"
        return if (raw is Enum<*>) raw.name else raw.toString()
    }

    private fun readStringListProp(target: Any, fieldName: String, getterName: String): List<String> {
        val raw = readRawProp(target, fieldName, getterName) as? List<*> ?: return emptyList()
        return raw.mapNotNull { it as? String }
    }
}
