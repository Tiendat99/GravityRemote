package com.gravity.remote

import com.gravity.remote.data.model.FailureDiagnosisDto
import com.gravity.remote.data.model.InteractiveStdinPromptDto
import com.gravity.remote.data.model.QuickReplyOptionDto
import com.gravity.remote.data.model.SmartRunContractResponse
import com.gravity.remote.data.model.SmartRunStatusDto
import com.gravity.remote.data.model.TerminalSummaryDto
import com.gravity.remote.data.remote.TaskTerminalState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint24SmartRunTerminalTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun ec92_smartRunContractAndFailureDiagnosisRoundTrip() {
        val contractRaw = """
            {
              "project_dir": "D:\\demo",
              "package_manager": "pnpm",
              "steps": [
                {
                  "id": "node_dev",
                  "label": "pnpm dev",
                  "kind": "service",
                  "command": "pnpm run dev",
                  "program": "pnpm.cmd",
                  "args": ["run", "dev"],
                  "risk_tags": ["external_network"]
                }
              ]
            }
        """.trimIndent()
        val contract = json.decodeFromString<SmartRunContractResponse>(contractRaw)
        assertEquals("pnpm", contract.package_manager)
        assertEquals("service", contract.steps.first().kind)
        assertTrue(contract.steps.first().risk_tags.contains("external_network"))

        val status = SmartRunStatusDto(
            run_id = "run_1",
            project_id = "p1",
            step_id = "node_dev",
            label = "pnpm dev",
            kind = "service",
            command = "pnpm run dev",
            state = "ready",
            service_url = "http://localhost:5173",
            stdin_prompt = InteractiveStdinPromptDto(
                prompt_line = "Continue? (y/n)",
                quick_replies = listOf(QuickReplyOptionDto("Yes", "y\n"), QuickReplyOptionDto("No", "n\n")),
            ),
            diagnosis = FailureDiagnosisDto(
                exit_code = 1,
                cache_key = "abc",
                cached = true,
                summary = "Port occupied",
                chat_prompt_draft = "Draft error without auto-send",
            ),
        )
        assertEquals("http://localhost:5173", status.service_url)
        assertEquals(2, status.stdin_prompt?.quick_replies?.size)
        assertTrue(status.diagnosis?.cached == true)
    }

    @Test
    fun ec93_terminalOsc133AndBackpressureState() {
        val term = json.decodeFromString<TerminalSummaryDto>(
            """{"id":"term_1","project_id":"p1","title":"PowerShell #1","prompt_state":"at_prompt","last_exit_code":42,"backpressure_paused":true,"unacked_bytes":210000,"backlog_bytes":240000}"""
        )
        assertEquals(42, term.last_exit_code)
        assertTrue(term.backpressure_paused)

        val st = TaskTerminalState(
            taskId = term.id,
            taskLabel = term.title,
            terminalId = term.id,
            exitCode = term.last_exit_code,
            osc133Phase = "D",
            osc133PromptState = term.prompt_state,
            backpressurePaused = term.backpressure_paused,
            unackedBytes = term.unacked_bytes,
        )
        assertEquals("D", st.osc133Phase)
        assertEquals(42, st.exitCode)
        assertFalse(st.isRunning)
    }
}
