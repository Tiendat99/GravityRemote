package com.gravity.remote

import com.gravity.remote.data.model.BurnForecastDto
import com.gravity.remote.data.model.CostInsightsResponse
import com.gravity.remote.data.model.ProviderCapabilitiesDto
import com.gravity.remote.data.model.SessionSummaryDto
import com.gravity.remote.data.model.UsageResponse
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint21EngineIntelligenceTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun providerCapabilitiesMatrixDecodesBackwardCompatAndNewFlags() {
        val legacyJson = """{"streaming_thoughts":true,"interactive_approval":true}"""
        val legacy = json.decodeFromString<ProviderCapabilitiesDto>(legacyJson)
        assertTrue(legacy.streaming_thoughts)
        assertFalse(legacy.in_app_mcp)
        assertTrue(legacy.modes.isEmpty())

        val richJson = """
            {
              "streaming_thoughts": true,
              "interactive_approval": true,
              "modes": ["default","plan","accept-edits","auto"],
              "efforts": ["low","medium","high"],
              "steer_lands": true,
              "steer_withdrawable": true,
              "asides": true,
              "rewind": true,
              "fork": true,
              "carry_to": true,
              "limits": true,
              "schedules": true,
              "idle_compact": true,
              "in_app_mcp": true
            }
        """.trimIndent()
        val rich = json.decodeFromString<ProviderCapabilitiesDto>(richJson)
        assertEquals(listOf("default", "plan", "accept-edits", "auto"), rich.modes)
        assertEquals(listOf("low", "medium", "high"), rich.efforts)
        assertTrue(rich.steer_lands && rich.steer_withdrawable && rich.idle_compact && rich.in_app_mcp)
    }

    @Test
    fun burnForecastAndSessionSummaryDecodeCorrectly() {
        val raw = """
            {
              "id": "sess-21",
              "project_id": "proj-1",
              "provider": "claude_code",
              "status": "idle",
              "burn_forecast": {
                "is_cold": true,
                "reason": "idle_expired",
                "idle_minutes": 24,
                "estimated_cold_write_tokens": 64000,
                "message_vi": "Phiên nguội 24p — gửi tiếp sẽ ghi mới ~64k token",
                "message_en": "Idle 24m — next send writes ~64k cold tokens"
              }
            }
        """.trimIndent()
        val summary = json.decodeFromString<SessionSummaryDto>(raw)
        val bf: BurnForecastDto? = summary.burn_forecast
        assertNotNull(bf)
        assertTrue(bf!!.is_cold)
        assertEquals("idle_expired", bf.reason)
        assertEquals(64_000L, bf.estimated_cold_write_tokens)
    }

    @Test
    fun usageNearLimitAndCostInsightsDecodeAndWsEventParses() {
        val usageRaw = """
            {
              "cached_at": "2026-12-15T10:00:00Z",
              "buckets": [
                {"provider":"claude_code","bucket":"5h","plan_tier":"max","remaining_pct":2.5}
              ],
              "near_limit": [
                {"provider":"claude_code","bucket":"5h","plan_tier":"max","remaining_pct":2.5,"threshold_pct":3.0,"resets_at_unix":1800000000,"message":"Claude Code (5h) còn 2.5%"}
              ]
            }
        """.trimIndent()
        val usage = json.decodeFromString<UsageResponse>(usageRaw)
        assertEquals(1, usage.buckets.size)
        assertEquals(1, usage.near_limit.size)
        assertEquals("claude_code", usage.near_limit[0].provider)

        val insightsRaw = """
            {
              "warm_usd": 0.24,
              "cold_usd": 0.60,
              "output_usd": 0.75,
              "cache_hit_pct": 80.0,
              "guardrails_saved_tokens": 50000,
              "hourly_heatmap": [0,0,1,4,2]
            }
        """.trimIndent()
        val ins = json.decodeFromString<CostInsightsResponse>(insightsRaw)
        assertEquals(80.0, ins.cache_hit_pct, 0.01)
        assertEquals(50_000L, ins.guardrails_saved_tokens)
        assertEquals(5, ins.hourly_heatmap.size)

        val wsRaw = """{"type":"quota_near_limit","event_id":7,"provider":"codex","bucket":"primary","plan_tier":"plus","remaining_pct":4.0,"threshold_pct":5.0,"message":"Codex near limit"}"""
        val ev = WsProtocol.parseIncoming(wsRaw)
        assertTrue(ev is WsEvent.QuotaNearLimit)
        assertEquals("codex", (ev as WsEvent.QuotaNearLimit).provider)
    }
}
