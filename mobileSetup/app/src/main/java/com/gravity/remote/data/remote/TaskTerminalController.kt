package com.gravity.remote.data.remote

import com.gravity.remote.data.model.FailureDiagnosisDto
import com.gravity.remote.data.model.ProjectTaskDto
import com.gravity.remote.data.model.QuickReplyOptionDto
import com.gravity.remote.data.model.RunTaskResponse
import com.gravity.remote.data.model.SmartRunStatusDto
import com.gravity.remote.data.model.TerminalSummaryDto
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages streaming remote project task execution (`/ws/projects/{id}/tasks/stream`)
 * with graceful fallback to synchronous REST execution on older PC agents.
 */
internal class TaskTerminalController(
    private val apiClient: GravityApiClient,
    private val scope: CoroutineScope,
    private val genericErrorLabel: () -> String,
    private val fallbackRestRunner: suspend (pcId: String, projectId: String, taskId: String) -> Result<RunTaskResponse>,
) {
    private val _state = MutableStateFlow<TaskTerminalState?>(null)
    val state: StateFlow<TaskTerminalState?> = _state.asStateFlow()

    private var activeWs: WebSocket? = null
    private val taskJson = Json { ignoreUnknownKeys = true }

    fun start(
        pcId: String,
        baseUrl: String,
        accessToken: String,
        projectId: String,
        task: ProjectTaskDto,
    ) {
        stop()
        _state.value = TaskTerminalState(
            taskId = task.id,
            taskLabel = task.label,
            command = task.command,
            output = "",
            isRunning = true,
        )

        val receivedAnyFrame = AtomicBoolean(false)
        val ws = apiClient.openTaskStreamWebSocket(
            baseUrl = baseUrl,
            projectId = projectId,
            listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val authFrame = buildJsonObject {
                        put("type", "auth")
                        put("token", accessToken)
                    }.toString()
                    val startFrame = buildJsonObject {
                        put("type", "start")
                        put("task_id", task.id)
                    }.toString()
                    webSocket.send(authFrame)
                    webSocket.send(startFrame)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    receivedAnyFrame.set(true)
                    val obj = runCatching { taskJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                    when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                        "started" -> {
                            val cmd = obj["command"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            _state.update { cur ->
                                cur?.copy(command = cmd.ifBlank { cur.command }, isRunning = true)
                            }
                        }
                        "chunk" -> {
                            val data = obj["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (data.isNotEmpty()) {
                                _state.update { cur ->
                                    if (cur == null) return@update null
                                    val combined = cur.output + data
                                    val trimmed = if (combined.length > 40_000) combined.takeLast(40_000) else combined
                                    cur.copy(output = trimmed)
                                }
                            }
                        }
                        "done" -> {
                            val exitCode = obj["exit_code"]?.jsonPrimitive?.intOrNull ?: -1
                            val success = obj["success"]?.jsonPrimitive?.booleanOrNull ?: (exitCode == 0)
                            val cancelled = obj["cancelled"]?.jsonPrimitive?.booleanOrNull ?: false
                            val durationMs = obj["duration_ms"]?.jsonPrimitive?.longOrNull ?: 0L
                            _state.update { cur ->
                                cur?.copy(
                                    isRunning = false,
                                    exitCode = exitCode,
                                    success = success,
                                    cancelled = cancelled,
                                    durationMs = durationMs,
                                )
                            }
                            if (activeWs === webSocket) activeWs = null
                            webSocket.close(1000, "done")
                        }
                        "error" -> {
                            val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: genericErrorLabel()
                            _state.update { cur ->
                                cur?.copy(isRunning = false, success = false, error = msg)
                            }
                            if (activeWs === webSocket) activeWs = null
                            webSocket.close(1000, "error")
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (activeWs === webSocket) activeWs = null
                    if (!receivedAnyFrame.get()) {
                        scope.launch {
                            fallbackRestRunner(pcId, projectId, task.id)
                                .onSuccess { res ->
                                    _state.value = TaskTerminalState(
                                        taskId = res.task_id,
                                        taskLabel = task.label,
                                        command = task.command,
                                        output = res.output,
                                        isRunning = false,
                                        exitCode = res.exit_code,
                                        success = res.success,
                                        cancelled = false,
                                        durationMs = res.duration_ms,
                                    )
                                }
                                .onFailure { err ->
                                    _state.update { cur ->
                                        cur?.copy(isRunning = false, error = err.message ?: t.message)
                                    }
                                }
                        }
                    } else {
                        _state.update { cur ->
                            if (cur != null && cur.isRunning) {
                                cur.copy(isRunning = false, error = t.message ?: "Stream disconnected")
                            } else cur
                        }
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (activeWs === webSocket) activeWs = null
                    _state.update { cur ->
                        if (cur != null && cur.isRunning) cur.copy(isRunning = false) else cur
                    }
                }
            },
        )
        activeWs = ws
    }

    fun stop() {
        val ws = activeWs
        if (ws != null) {
            runCatching { ws.send("""{"type":"stop"}""") }
            _state.update { cur -> cur?.copy(cancelled = true) }
        }
    }

    fun clear() {
        stop()
        activeWs?.close(1000, "clear")
        activeWs = null
        _state.value = null
    }

    fun startSmartRunStream(
        baseUrl: String,
        accessToken: String,
        initial: SmartRunStatusDto,
    ) {
        stop()
        _state.value = TaskTerminalState(
            taskId = initial.step_id,
            taskLabel = initial.label,
            command = initial.command,
            output = "",
            isRunning = true,
            runId = initial.run_id,
            serviceUrl = initial.service_url,
            stdinPromptLine = initial.stdin_prompt?.prompt_line,
            stdinQuickReplies = initial.stdin_prompt?.quick_replies.orEmpty(),
            diagnosis = initial.diagnosis,
        )
        activeWs = apiClient.openSmartRunWebSocket(
            baseUrl = baseUrl,
            runId = initial.run_id,
            listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(buildJsonObject {
                        put("type", "auth")
                        put("token", accessToken)
                    }.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val obj = runCatching { taskJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                    when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                        "chunk" -> {
                            val data = obj["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (data.isNotEmpty()) {
                                _state.update { cur ->
                                    cur?.copy(output = (cur.output + data).takeLast(40_000))
                                }
                            }
                        }
                        "ready" -> {
                            val url = obj["service_url"]?.jsonPrimitive?.contentOrNull
                            _state.update { cur -> cur?.copy(serviceUrl = url, isRunning = true) }
                        }
                        "stdin_prompt" -> {
                            val p = obj["prompt"]?.jsonObject ?: return
                            val line = p["prompt_line"]?.jsonPrimitive?.contentOrNull
                            val replies = runCatching {
                                p["quick_replies"]?.jsonArray?.map {
                                    taskJson.decodeFromJsonElement<QuickReplyOptionDto>(it)
                                }.orEmpty()
                            }.getOrDefault(emptyList())
                            _state.update { cur -> cur?.copy(stdinPromptLine = line, stdinQuickReplies = replies) }
                        }
                        "diagnosis" -> {
                            val d = obj["diagnosis"]?.let {
                                runCatching { taskJson.decodeFromJsonElement<FailureDiagnosisDto>(it) }.getOrNull()
                            }
                            _state.update { cur -> cur?.copy(diagnosis = d) }
                        }
                        "done" -> {
                            val exitCode = obj["exit_code"]?.jsonPrimitive?.intOrNull ?: -1
                            val success = obj["success"]?.jsonPrimitive?.booleanOrNull ?: (exitCode == 0)
                            val cancelled = obj["cancelled"]?.jsonPrimitive?.booleanOrNull ?: false
                            val diag = obj["diagnosis"]?.let {
                                runCatching { taskJson.decodeFromJsonElement<FailureDiagnosisDto>(it) }.getOrNull()
                            }
                            _state.update { cur ->
                                cur?.copy(
                                    isRunning = false,
                                    exitCode = exitCode,
                                    success = success,
                                    cancelled = cancelled,
                                    stdinPromptLine = null,
                                    stdinQuickReplies = emptyList(),
                                    diagnosis = diag ?: cur.diagnosis,
                                )
                            }
                        }
                    }
                }
            },
        )
    }

    fun connectTerminalStream(
        baseUrl: String,
        accessToken: String,
        terminal: TerminalSummaryDto,
    ) {
        stop()
        _state.value = TaskTerminalState(
            taskId = terminal.id,
            taskLabel = terminal.title,
            command = terminal.shell,
            output = "",
            isRunning = terminal.alive,
            exitCode = terminal.last_exit_code,
            terminalId = terminal.id,
            osc133PromptState = terminal.prompt_state,
            backpressurePaused = terminal.backpressure_paused,
            unackedBytes = terminal.unacked_bytes,
        )
        activeWs = apiClient.openTerminalWebSocket(
            baseUrl = baseUrl,
            terminalId = terminal.id,
            listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(buildJsonObject {
                        put("type", "auth")
                        put("token", accessToken)
                    }.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val obj = runCatching { taskJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                    when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                        "snapshot" -> {
                            val out = obj["output"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            _state.update { cur -> cur?.copy(output = out.takeLast(40_000)) }
                        }
                        "output" -> {
                            val clean = obj["clean_data"]?.jsonPrimitive?.contentOrNull
                                ?: obj["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val rawLen = obj["data"]?.jsonPrimitive?.contentOrNull?.length ?: clean.length
                            val seq = obj["seq"]?.jsonPrimitive?.longOrNull ?: 0L
                            val unacked = obj["unacked_bytes"]?.jsonPrimitive?.longOrNull ?: 0L
                            val paused = obj["backpressure_paused"]?.jsonPrimitive?.booleanOrNull ?: false
                            _state.update { cur ->
                                cur?.copy(
                                    output = (cur.output + clean).takeLast(40_000),
                                    unackedBytes = unacked,
                                    backpressurePaused = paused,
                                )
                            }
                            if (rawLen > 0) {
                                webSocket.send(buildJsonObject {
                                    put("type", "ack")
                                    put("chars", rawLen)
                                    put("seq", seq)
                                }.toString())
                            }
                        }
                        "osc133" -> {
                            val phase = obj["phase"]?.jsonPrimitive?.contentOrNull
                            val pstate = obj["prompt_state"]?.jsonPrimitive?.contentOrNull
                            val ec = obj["exit_code"]?.jsonPrimitive?.intOrNull
                            _state.update { cur ->
                                cur?.copy(
                                    osc133Phase = phase,
                                    osc133PromptState = pstate ?: cur.osc133PromptState,
                                    exitCode = ec ?: cur.exitCode,
                                )
                            }
                        }
                        "backpressure" -> {
                            val paused = obj["paused"]?.jsonPrimitive?.booleanOrNull ?: false
                            val unacked = obj["unacked_bytes"]?.jsonPrimitive?.longOrNull ?: 0L
                            _state.update { cur ->
                                cur?.copy(backpressurePaused = paused, unackedBytes = unacked)
                            }
                        }
                        "exited" -> {
                            val ec = obj["exit_code"]?.jsonPrimitive?.intOrNull
                            _state.update { cur -> cur?.copy(isRunning = false, exitCode = ec, osc133PromptState = "exited") }
                        }
                    }
                }
            },
        )
    }

    fun sendSmartRunStdin(input: String) {
        activeWs?.send(buildJsonObject {
            put("type", "stdin")
            put("data", input)
        }.toString())
        _state.update { cur -> cur?.copy(stdinPromptLine = null, stdinQuickReplies = emptyList()) }
    }

    fun sendTerminalCommand(command: String) {
        activeWs?.send(buildJsonObject {
            put("type", "command")
            put("command", command)
        }.toString())
    }
}
