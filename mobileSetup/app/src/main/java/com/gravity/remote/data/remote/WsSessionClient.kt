package com.gravity.remote.data.remote

import com.gravity.remote.data.model.PromptImageAttachment
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class WsConnectionState {
    DISCONNECTED,
    CONNECTING,
    ONLINE,
    RECONNECTING,
    UNAUTHORIZED,
    CLOSED,
}

class WsSessionClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String,
    private val sessionId: String,
    private val token: String,
    private val scope: CoroutineScope,
    private val pathOverride: String? = null,
) {
    private val _connectionState = MutableStateFlow(WsConnectionState.DISCONNECTED)
    val connectionState: StateFlow<WsConnectionState> = _connectionState.asStateFlow()

    private val _events = Channel<WsEvent>(Channel.UNLIMITED)
    val events: Flow<WsEvent> = _events.receiveAsFlow()

    private val lastEventId = AtomicLong(0L)
    private val intentionallyClosed = AtomicBoolean(false)
    private var reconnectDelayMs = 1000L
    private var reconnectJob: Job? = null

    @Volatile
    private var activeSocket: WebSocket? = null

    val currentBaseUrl: String get() = baseUrl

    fun currentLastEventId(): Long = lastEventId.get()

    fun setLastEventId(value: Long) {
        lastEventId.set(value.coerceAtLeast(0L))
    }

    fun connect() {
        intentionallyClosed.set(false)
        reconnectJob?.cancel()
        openSocket(isReconnect = false)
    }

    fun close() {
        intentionallyClosed.set(true)
        reconnectJob?.cancel()
        activeSocket?.close(1000, "Client closed")
        activeSocket = null
        _connectionState.value = WsConnectionState.CLOSED
    }

    fun sendPrompt(
        text: String,
        images: List<PromptImageAttachment> = emptyList(),
        clientMsgId: String? = null,
    ): Boolean = activeSocket?.send(WsProtocol.encodePrompt(text, images, clientMsgId)) == true

    fun sendApproval(requestId: String, decision: String): Boolean =
        activeSocket?.send(WsProtocol.encodeApprovalResponse(requestId, decision)) == true

    fun sendCancel(): Boolean =
        activeSocket?.send(WsProtocol.encodeCancel()) == true

    fun sendPing(): Boolean =
        activeSocket?.send(WsProtocol.encodePing()) == true

    fun sendSyncHello(
        projectsV: Long,
        conversationsV: Long,
        sessionsV: Long,
        configV: Long,
    ): Boolean = activeSocket?.send(
        WsProtocol.encodeSyncHello(projectsV, conversationsV, sessionsV, configV)
    ) == true

    private fun openSocket(isReconnect: Boolean) {
        if (intentionallyClosed.get()) return
        activeSocket?.cancel()
        _connectionState.value =
            if (isReconnect) WsConnectionState.RECONNECTING else WsConnectionState.CONNECTING

        val wsBase = baseUrl.trimEnd('/')
            .replaceFirst("https://", "wss://", ignoreCase = true)
            .replaceFirst("http://", "ws://", ignoreCase = true)
        val url = if (pathOverride != null) {
            "$wsBase$pathOverride"
        } else {
            val sidEnc = URLEncoder.encode(sessionId, "UTF-8")
            "$wsBase/ws/sessions/$sidEnc?last_event_id=${lastEventId.get()}"
        }

        val req = Request.Builder().url(url).build()
        activeSocket = httpClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (webSocket !== activeSocket) return
                    webSocket.send(WsProtocol.encodeAuth(token, lastEventId.get()))
                    reconnectDelayMs = 1000L
                    _connectionState.value = WsConnectionState.ONLINE
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (webSocket !== activeSocket) return
                    val event = WsProtocol.parseIncoming(text) ?: return
                    if (event is WsEvent.ErrorEvent &&
                        (event.message.contains("Invalid or expired token", ignoreCase = true) ||
                            event.message.contains("Unauthorized WebSocket", ignoreCase = true))
                    ) {
                        _connectionState.value = WsConnectionState.UNAUTHORIZED
                        return
                    }
                    val prev = lastEventId.get()
                    if (event is WsEvent.HistoryReplace) {
                        if (event.eventId > prev) lastEventId.set(event.eventId)
                        _events.trySend(event)
                        return
                    }
                    if (event.eventId > 0L && event.eventId <= prev && event !is WsEvent.ApprovalRequired) {
                        return
                    }
                    if (event.eventId > prev) {
                        lastEventId.set(event.eventId)
                    }
                    _events.trySend(event)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (webSocket !== activeSocket) return
                    if (_connectionState.value == WsConnectionState.UNAUTHORIZED) return
                    scheduleReconnect(httpStatus = null)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (webSocket !== activeSocket) return
                    val code = response?.code
                    if (code == 401) {
                        _connectionState.value = WsConnectionState.UNAUTHORIZED
                        return
                    }
                    if (code == 404) {
                        _connectionState.value = WsConnectionState.CLOSED
                        return
                    }
                    scheduleReconnect(httpStatus = code)
                }
            },
        )
    }

    private fun scheduleReconnect(httpStatus: Int?) {
        if (intentionallyClosed.get()) {
            _connectionState.value = WsConnectionState.CLOSED
            return
        }
        if (httpStatus == 401) {
            _connectionState.value = WsConnectionState.UNAUTHORIZED
            return
        }
        _connectionState.value = WsConnectionState.RECONNECTING
        val delayMs = reconnectDelayMs
        reconnectDelayMs = (reconnectDelayMs * 2L).coerceAtMost(5000L)
        reconnectJob?.cancel()
        reconnectJob = scope.launch(Dispatchers.IO) {
            delay(delayMs)
            if (!intentionallyClosed.get()) {
                openSocket(isReconnect = true)
            }
        }
    }
}
