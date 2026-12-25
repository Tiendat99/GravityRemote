package com.gravity.remote

import com.gravity.remote.data.model.ArenaPickRequest
import com.gravity.remote.data.model.ArenaRunDto
import com.gravity.remote.data.model.ArenaStartRequest
import com.gravity.remote.data.model.FileTreeEntryDto
import com.gravity.remote.ui.screens.filterFileTreeEntries
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sprint 32 & 33 unit tests:
 * - EC-131..EC-133: Arena DTO serialization & defaults.
 * - EC-134: Mobile File Explorer tree filtering and directory-first ordering.
 */
class Sprint32And33CockpitTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun ec131_arenaDtosSerializeAndDecodeCleanly() {
        val req = ArenaStartRequest(
            project_id = "proj-1",
            prompt = "Fix flaky retry loop",
            providers = listOf("claude_code", "codex"),
            carry_changes = true,
        )
        val encoded = json.encodeToString(ArenaStartRequest.serializer(), req)
        assertTrue(encoded.contains("claude_code"))
        assertTrue(encoded.contains("codex"))

        val rawRun = """
            {
              "id":"arena_1",
              "project_id":"proj-1",
              "project_name":"Demo",
              "prompt":"Fix flaky retry loop",
              "status":"ready",
              "contenders":[
                {"provider":"claude_code","display_name":"Claude Code","session_id":"s1","status":"idle","files_changed":2,"insertions":14,"deletions":3,"merge_clean":true},
                {"provider":"codex","display_name":"OpenAI Codex","session_id":"s2","status":"idle","files_changed":1,"insertions":6,"deletions":2,"merge_clean":true}
              ]
            }
        """.trimIndent()
        val decoded = json.decodeFromString(ArenaRunDto.serializer(), rawRun)
        assertEquals("arena_1", decoded.id)
        assertEquals(2, decoded.contenders.size)
        assertEquals(14, decoded.contenders[0].insertions)

        val pickJson = json.encodeToString(ArenaPickRequest.serializer(), ArenaPickRequest("s1", dry_run = true))
        assertTrue(pickJson.contains("\"winner\":\"s1\""))
    }

    @Test
    fun ec134_fileExplorerFiltersAndSortsDirsFirst() {
        val entries = listOf(
            FileTreeEntryDto(path = "src/Main.kt", name = "Main.kt", is_dir = false, size = 120),
            FileTreeEntryDto(path = "src/utils", name = "utils", is_dir = true, size = 0),
            FileTreeEntryDto(path = "README.md", name = "README.md", is_dir = false, size = 450),
            FileTreeEntryDto(path = "src/utils/Helper.kt", name = "Helper.kt", is_dir = false, size = 80),
        )
        val all = filterFileTreeEntries(entries, "")
        assertTrue(all.first().is_dir)
        assertEquals("src/utils", all.first().path)

        val ktOnly = filterFileTreeEntries(entries, ".kt")
        assertEquals(2, ktOnly.size)
        assertEquals("src/Main.kt", ktOnly[0].path)
        assertEquals("src/utils/Helper.kt", ktOnly[1].path)
    }
}
