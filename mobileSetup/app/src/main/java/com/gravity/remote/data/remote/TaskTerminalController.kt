package com.gravity.remote.data.remote

import com.gravity.remote.data.model.ProjectTaskDto
import com.gravity.remote.data.model.RunTaskResponse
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
}
