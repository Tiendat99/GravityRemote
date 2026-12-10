package com.gravity.remote

import com.gravity.remote.tunnel.NativeTunnelBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class Sprint17aNativeBridgeTest {

    @Test
    fun `NativeTunnelBridge degrades gracefully when libgravity_tunnel is absent in JVM test`() {
        assertFalse(NativeTunnelBridge.isNativeAvailable())
        assertNull(NativeTunnelBridge.start(ByteArray(32) { 1 }, null))
        assertNull(NativeTunnelBridge.openLocalProxyForPc("abc", emptyList(), null))
        NativeTunnelBridge.closeLocalProxy("abc")
        NativeTunnelBridge.notifyNetworkChanged()
        NativeTunnelBridge.stop()
        assertEquals("X-Gravity-Local-Secret", NativeTunnelBridge.LOCAL_SECRET_HEADER)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `NativeTunnelBridge rejects invalid seed length before JNI call`() {
        NativeTunnelBridge.start(ByteArray(16), null)
    }
}
