package com.gravity.remote

import com.gravity.remote.data.model.ProviderProxyStatusDto
import com.gravity.remote.data.model.ScheduledTaskDto
import com.gravity.remote.data.model.SchedulesListResponse
import com.gravity.remote.data.model.SearchResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint25SchedulesSearchProxyTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun ec94_ec95_schedulesAndEngineHoldsDecode() {
        val raw = """
            {
              "schedules": [
                {
                  "id": "sched_1",
                  "name": "Nightly Check",
                  "project_id": "p1",
                  "prompt": "cargo test",
                  "trigger": { "kind": "cron", "expression": "0 2 * * *" },
                  "mode": "default",
                  "use_worktree": true,
                  "enabled": true,
                  "created_by_ai": false,
                  "pending_confirmation": false
                }
              ],
              "holds": [
                {
                  "provider": "claude_code",
                  "reason": "usage_limit",
                  "resets_at": "2026-12-17T12:00:00Z",
                  "recorded_at": "2026-12-17T11:30:00Z"
                }
              ]
            }
        """.trimIndent()
        val parsed = json.decodeFromString<SchedulesListResponse>(raw)
        assertEquals(1, parsed.schedules.size)
        val task: ScheduledTaskDto = parsed.schedules.first()
        assertEquals("cron", task.trigger.kind)
        assertTrue(task.use_worktree)
        assertEquals("claude_code", parsed.holds.first().provider)
    }

    @Test
    fun ec97_ec98_threeCliSearchAndProxyStatusDecode() {
        val searchRaw = """
            {
              "query": "Quantum",
              "hits": [
                {
                  "session_id": "conv_1",
                  "provider": "codex",
                  "title": "Fix race",
                  "snippet": "...around Quantum token...",
                  "match_count": 2
                }
              ],
              "files_scanned": 210,
              "prefilter_skipped": 208,
              "delta_reads": 1,
              "cancelled": false,
              "duration_ms": 42
            }
        """.trimIndent()
        val search = json.decodeFromString<SearchResponse>(searchRaw)
        assertEquals(210, search.files_scanned)
        assertEquals(208, search.prefilter_skipped)
        assertFalse(search.cancelled)
        assertTrue(search.duration_ms < 200L)

        val proxy = json.decodeFromString<ProviderProxyStatusDto>(
            """{"enabled":true,"listening_url":"http://127.0.0.1:54321","upstream_url":"https://openrouter.ai/api/v1","has_api_key":true,"masked_api_key":"sk-***abcd"}"""
        )
        assertTrue(proxy.enabled)
        assertTrue(proxy.has_api_key)
        assertEquals("sk-***abcd", proxy.masked_api_key)
        assertNull(proxy.model_override)
    }
}
