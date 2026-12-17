package com.gravity.remote

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.gravity.remote.data.local.AppPreferencesRepository
import com.gravity.remote.data.model.WorkspaceSessionState
import com.gravity.remote.data.remote.GravityApiClient
import com.gravity.remote.data.remote.WorkspaceStateStore
import com.gravity.remote.ui.components.VoiceDraftMerger
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Sprint20WorktreeVoiceTest {

    @Test
    fun worktreeApiRoundtripAndMergeConflictDryRun() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val client = GravityApiClient()
            val base = server.url("/").toString().trimEnd('/')

            // 1. createSession with use_worktree + carry_changes
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """{"session_id":"sess_wt_1","project_id":"p1","model":"sonnet","mode":"default","title":"New","status":"initializing","provider":"claude_code","cwd":"C:\\wt\\sess_wt_1","worktree_path":"C:\\wt\\sess_wt_1","worktree_branch":"gr/claude/wt1","worktree_owner_session_id":"sess_wt_1","seeded_files":[".env.local"],"carried_changes":true}"""
                    )
            )
            val created = client.createSession(
                baseUrl = base,
                token = "tok_wt",
                projectId = "p1",
                model = "sonnet",
                mode = "default",
                provider = "claude_code",
                useWorktree = true,
                carryChanges = true,
            )
            assertEquals("gr/claude/wt1", created.worktree_branch)
            assertEquals(listOf(".env.local"), created.seeded_files)
            assertTrue(created.carried_changes)
            val createReq = server.takeRequest()
            assertEquals("/api/sessions", createReq.path)
            val reqBody = createReq.body.readUtf8()
            assertTrue(reqBody.contains("\"use_worktree\":true"))
            assertTrue(reqBody.contains("\"carry_changes\":true"))

            // 2. getSessionDiff
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"branch":"gr/claude/wt1","files":[{"status":"M","path":"src/main.rs"}],"diff_text":"+fn worktree() {}","truncated":false}""")
            )
            val diff = client.getSessionDiff(base, "tok_wt", "sess_wt_1")
            assertEquals("gr/claude/wt1", diff.branch)
            assertEquals(1, diff.files.size)

            // 3. mergeWorktree dry_run + 409 conflict decode
            server.enqueue(
                MockResponse()
                    .setResponseCode(409)
                    .setBody("""{"dry_run":false,"has_conflicts":true,"conflict_files":["README.md"],"commits_to_merge":1,"commit_subjects":["feat: edit"],"merged":false,"message":"Merge blocked"}""")
            )
            val mergeConflict = client.mergeWorktree(base, "tok_wt", "sess_wt_1", dryRun = false, confirm = true)
            assertTrue(mergeConflict.has_conflicts)
            assertFalse(mergeConflict.merged)
            assertEquals(listOf("README.md"), mergeConflict.conflict_files)

            // 4. getWorktreeFacts + deleteWorktree
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"worktree_path":"C:\\wt\\sess_wt_1","branch":"gr/claude/wt1","repo_root":"D:\\repo","uncommitted_files":2,"untracked_files":1,"branch_only_commits":3,"active_sessions":1,"age_days":9,"stale_warning_gt_7d":true,"exists":true,"owner_session_id":"sess_wt_1"}""")
            )
            val facts = client.getWorktreeFacts(base, "tok_wt", "sess_wt_1")
            assertEquals(2, facts.uncommitted_files)
            assertEquals(1, facts.untracked_files)
            assertEquals(3, facts.branch_only_commits)
            assertTrue(facts.stale_warning_gt_7d)

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"removed":true,"handed_over_to":null,"worktree_path":"C:\\wt\\sess_wt_1","branch":"gr/claude/wt1","message":"Worktree removed and pruned"}""")
            )
            val del = client.deleteWorktree(base, "tok_wt", "sess_wt_1")
            assertTrue(del.removed)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun inlineVoiceDraftMergerAndOfflinePersistence() = runBlocking {
        // 1. Bilingual VI-EN mixed code keywords streaming without duplicating existing prefix
        val base = "Hãy kiểm tra"
        val partial1 = VoiceDraftMerger.mergePartial(base, "file MultiPcCoordinator.kt")
        assertEquals("Hãy kiểm tra file MultiPcCoordinator.kt", partial1)
        val partial2 = VoiceDraftMerger.mergePartial(base, "file MultiPcCoordinator.kt và hàm fetchWorktreeFacts")
        assertEquals("Hãy kiểm tra file MultiPcCoordinator.kt và hàm fetchWorktreeFacts", partial2)
        val committed = VoiceDraftMerger.commitFinal(base, "file MultiPcCoordinator.kt và hàm fetchWorktreeFacts")
        assertEquals(partial2, committed)

        // 2. RMS bars remain bounded in [0.18f, 1.0f]
        val bars = VoiceDraftMerger.normalizeRmsToBars(8.5f, barCount = 12, phase = 3)
        assertEquals(12, bars.size)
        assertTrue(bars.all { it in 0.18f..1.0f })
        assertEquals("vi-VN", VoiceDraftMerger.defaultLocaleTag(true))
        assertEquals("en-US", VoiceDraftMerger.toggleLocaleTag("vi-VN"))

        // 3. Partial transcript saved into composerDraftByScope survives disconnect/reload (EC-79)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ioDispatcher = Executors.newFixedThreadPool(2).asCoroutineDispatcher()
        val writeError = AtomicReference<Throwable?>(null)
        val errorHandler = CoroutineExceptionHandler { _, err -> writeError.compareAndSet(null, err) }
        val dsScope = CoroutineScope(SupervisorJob() + ioDispatcher)
        val storeScope = CoroutineScope(SupervisorJob() + ioDispatcher + errorHandler)
        val storeFile = File(app.cacheDir, "sprint20_test_${UUID.randomUUID()}.preferences_pb")
        val testDataStore = PreferenceDataStoreFactory.create(scope = dsScope) { storeFile }
        val prefs = AppPreferencesRepository(app, testDataStore)
        try {
            val wsFlow = MutableStateFlow(WorkspaceSessionState())
            val store = WorkspaceStateStore(prefs, storeScope, wsFlow)
            val draftScopeKey = "pc1:proj1:sess_voice_ec79"
            store.saveComposerDraft(draftScopeKey, committed)
            assertEquals(committed, store.getComposerDraft(draftScopeKey))
            // Wait deterministically for the isolated DataStore write job to complete and flush
            val persisted = withTimeout(15_000L) {
                storeScope.coroutineContext[Job]?.children?.toList()?.forEach { it.join() }
                writeError.get()?.let { throw AssertionError("DataStore write failed", it) }
                prefs.workspaceStateFlow.first { it.composerDraftByScope[draftScopeKey] == committed }
            }
            assertEquals(committed, persisted.composerDraftByScope[draftScopeKey])
        } finally {
            storeScope.cancel()
            dsScope.cancel()
            ioDispatcher.close()
            runCatching { storeFile.delete() }
        }
    }
}
