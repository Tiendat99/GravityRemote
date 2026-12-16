package com.gravity.remote

import com.gravity.remote.data.model.DiffHunkDto
import com.gravity.remote.data.model.PartialCommitResponse
import com.gravity.remote.data.model.PushDiagnosisDto
import com.gravity.remote.data.model.RewindPreviewDto
import com.gravity.remote.data.model.TimelineIndexEntryDto
import com.gravity.remote.ui.screens.BranchSafetyGuard
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint23TimeMachineReviewGitTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `EC-90 timeline index and FR-34 provenance gate conflict decode accurately`() {
        val idx = json.decodeFromString<TimelineIndexEntryDto>(
            """{"entry_id":"tl_1","session_id":"s1","turn_index":3,"timestamp_unix":1780000000,"provider":"codex","summary":"Refactor auth","gloss":"Cleaned auth tokens","files":["src/auth.rs"],"byte_offset":128,"byte_len":512}"""
        )
        assertEquals("tl_1", idx.entry_id)
        assertEquals(3, idx.turn_index)
        assertEquals("Cleaned auth tokens", idx.gloss)

        val preview = json.decodeFromString<RewindPreviewDto>(
            """{"entry_id":"tl_1","session_id":"s1","turn_index":3,"tier":2,"has_provenance_conflict":true,"blocked_files":[{"path":"src/auth.rs","status":"diverged","safe_to_restore":false}]}"""
        )
        assertTrue(preview.has_provenance_conflict)
        assertEquals("diverged", preview.blocked_files.first().status)
    }

    @Test
    fun `EC-91 BranchSafetyGuard warns on protected main branch and mismatched review branch`() {
        assertNotNull(BranchSafetyGuard.evaluate("main", "main"))
        assertNotNull(BranchSafetyGuard.evaluate("master", "feat/x"))
        assertNotNull(BranchSafetyGuard.evaluate("feat/b", "feat/a"))
        assertNull(BranchSafetyGuard.evaluate("feat/a", "feat/a"))
    }

    @Test
    fun `EC-91 Hunk partial commit and PushDiagnosis recovery actions deserialize cleanly`() {
        val hunk = json.decodeFromString<DiffHunkDto>(
            """{"hunk_id":"hunk_0_12","file":"app.rs","header":"@@ -12,2 +12,4 @@","old_start":12,"new_start":12,"lines":["+fn added() {}"]}"""
        )
        assertEquals("hunk_0_12", hunk.hunk_id)

        val partial = json.decodeFromString<PartialCommitResponse>(
            """{"commit_oid":"deadbeef1234","committed_hunks":1,"warnings":["Partial commit risk in 'app.rs'"],"message":"Committed 1 hunk(s)"}"""
        )
        assertEquals(1, partial.committed_hunks)
        assertEquals(1, partial.warnings.size)

        val diag = json.decodeFromString<PushDiagnosisDto>(
            """{"kind":"ssh_key_refused","summary":"SSH key auth failed","recommended_action":"switch_https","actions":["switch_https"]}"""
        )
        assertEquals("ssh_key_refused", diag.kind)
        assertEquals("switch_https", diag.recommended_action)
    }
}
