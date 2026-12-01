package com.gravity.remote.discovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

object WolSender {
    fun parseMacBytes(macAddress: String): ByteArray? {
        val clean = macAddress.trim().replace(":", "").replace("-", "")
        if (clean.length != 12) return null
        return runCatching {
            ByteArray(6) { idx ->
                clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }

    fun buildMagicPacket(macAddress: String): ByteArray? {
        val mac = parseMacBytes(macAddress) ?: return null
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (rep in 0 until 16) {
            System.arraycopy(mac, 0, packet, 6 + rep * 6, 6)
        }
        return packet
    }

    suspend fun sendWakeOnLan(macAddress: String, broadcastIp: String = "255.255.255.255"): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = buildMagicPacket(macAddress)
                    ?: throw IllegalArgumentException("Địa chỉ MAC không hợp lệ: $macAddress")
                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    val addr = InetAddress.getByName(broadcastIp)
                    val pkt = DatagramPacket(payload, payload.size, addr, 9)
                    sock.send(pkt)
                }
            }
        }
}
