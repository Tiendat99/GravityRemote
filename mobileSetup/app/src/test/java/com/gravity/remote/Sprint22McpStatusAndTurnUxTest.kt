package com.gravity.remote

import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import com.gravity.remote.data.remote.SessionStreamStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint22McpStatusAndTurnUxTest {

    @Test
    fun `EC-87 StatusMachine precedence awaiting_permission beats awaiting_input beats running`() {
        assertEquals(
            "awaiting_permission",
            SessionStreamStore.projectEffectiveStatus("running", hasPermissionGate = true, hasInputGate = true),
        )
        assertEquals(
            "awaiting_input",
            SessionStreamStore.projectEffectiveStatus("running", hasPermissionGate = false, hasInputGate = true),
        )
        assertEquals(
            "running",
            SessionStreamStore.projectEffectiveStatus("running", hasPermissionGate = false, hasInputGate = false),
        )
    }

    @Test
    fun `EC-87 PromptMirror suppresses UUID and multiset text echoes with 60s expiry`() {
        val mirror = SessionStreamStore.PromptMirror(ttlMs = 60_000L)
        mirror.recordOutbound("cid-100", "hello world", nowMs = 1_000L)
        assertTrue(mirror.consumeIfEcho("cid-100", "hello world", nowMs = 2_000L))
        assertFalse(mirror.consumeIfEcho("cid-100", "hello world", nowMs = 3_000L))

        mirror.recordOutbound(null, "repeat", nowMs = 10_000L)
        mirror.recordOutbound(null, "repeat", nowMs = 10_500L)
        assertTrue(mirror.consumeIfEcho(null, "repeat", nowMs = 11_000L))
        assertTrue(mirror.consumeIfEcho(null, "repeat", nowMs = 12_000L))
        assertFalse(mirror.consumeIfEcho(null, "repeat", nowMs = 13_000L))

        mirror.recordOutbound("cid-expired", "stale", nowMs = 20_000L)
        assertFalse(mirror.consumeIfEcho("cid-expired", "stale", nowMs = 85_000L))
    }

    @Test
    fun `EC-89 word boundary smoothing holds partial word until boundary or flushAll`() {
        val (emit1, hold1) = SessionStreamStore.smoothWordBoundarySplit("Hello wor", flushAll = false)
        assertEquals("Hello ", emit1)
        assertEquals("wor", hold1)

        val (emit2, hold2) = SessionStreamStore.smoothWordBoundarySplit("partial", flushAll = false)
        assertEquals("", emit2)
        assertEquals("partial", hold2)

        val (emit3, hold3) = SessionStreamStore.smoothWordBoundarySplit("partial", flushAll = true)
        assertEquals("partial", emit3)
        assertEquals("", hold3)
        assertEquals(1200L, SessionStreamStore.MIN_LIVE_MS)
    }

    @Test
    fun `EC-86 EC-87 EC-89 WS events parse wrap_up_card state_reconcile prompt_unsent steer and queue`() {
        val wrap = WsProtocol.parseIncoming(
            """{"type":"wrap_up_card","run_id":"r1","summary":"Fixed auth.","question":"Run tests now?","actions":[{"label":"Run tests","prompt":"Run unit tests"}]}"""
        ) as WsEvent.WrapUpCard
        assertEquals("Fixed auth.", wrap.summary)
        assertEquals(1, wrap.actions.size)

        val rec = WsProtocol.parseIncoming(
            """{"type":"state_reconcile","epoch":2,"seq":5,"effective_status":"awaiting_input","base_activity":"running","cancelled_gate_ids":["req_old"],"queue_paused":true}"""
        ) as WsEvent.StateReconcile
        assertEquals(2L, rec.epoch)
        assertEquals("awaiting_input", rec.effectiveStatus)
        assertEquals(listOf("req_old"), rec.cancelledGateIds)
        assertTrue(rec.queuePaused)

        val unsent = WsProtocol.parseIncoming(
            """{"type":"prompt_unsent","text":"Draft not started","client_msg_id":"c_9"}"""
        ) as WsEvent.PromptUnsent
        assertEquals("Draft not started", unsent.text)

        val q = WsProtocol.parseIncoming(
            """{"type":"queue_updated","paused":true,"queue":[{"queue_id":"q1","text":"Next prompt"}]}"""
        ) as WsEvent.QueueUpdated
        assertTrue(q.paused)
        assertEquals("q1", q.queue.first().queue_id)
    }
}
