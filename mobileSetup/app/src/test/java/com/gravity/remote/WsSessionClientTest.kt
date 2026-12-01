package com.gravity.remote

import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.remote.WsConnectionState
import com.gravity.remote.data.remote.WsSessionClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WsSessionClientTest {
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    @Test
    fun wsStream_sendsFirstFrameAuthReceivesEventsAndDeduplicatesReplay() = runBlocking {
        val authMsgReceived = CompletableDeferred<String>()
        val approvalMsgReceived = CompletableDeferred<String>()

        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"event_id":1,"type":"session_state","status":"running","model":"flash","mode":"default"}""")
                        webSocket.send("""{"event_id":2,"type":"text_delta","text":"Hello "}""")
                        webSocket.send("""{"event_id":3,"type":"approval_required","request_id":"req_9","title":"Run pytest","detail":"pytest","options":["allow_once","deny"],"timeout_seconds":60}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (text.contains("\"type\":\"auth\"")) {
                            authMsgReceived.complete(text)
                        } else if (text.contains("approval_response")) {
                            approvalMsgReceived.complete(text)
                            webSocket.close(1000, "Simulate drop")
                        }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                    }
                }
            )
        )
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"event_id":2,"type":"text_delta","text":"Hello "}""")
                        webSocket.send("""{"event_id":4,"type":"text_delta","text":"world!"}""")
                        webSocket.send("""{"event_id":5,"type":"turn_complete","finish_reason":"stop"}""")
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                    }
                }
            )
        )

        val okClient = OkHttpClient()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val wsClient = WsSessionClient(
            httpClient = okClient,
            baseUrl = baseUrl,
            sessionId = "sess_1",
            token = "tok_test",
            scope = scope,
        )

        val textEvents = mutableListOf<String>()
        val doneDeferred = CompletableDeferred<Unit>()
        val collectJob = launch {
            wsClient.events.collect { ev ->
                when (ev) {
                    is WsEvent.TextDelta -> textEvents += ev.text
                    is WsEvent.ApprovalRequired -> wsClient.sendApproval(ev.requestId, "allow_once")
                    is WsEvent.TurnComplete -> doneDeferred.complete(Unit)
                    else -> {}
                }
            }
        }

        wsClient.connect()
        withTimeout(5000) {
            wsClient.connectionState.filter { it == WsConnectionState.ONLINE }.first()
            val authFrame = authMsgReceived.await()
            assertTrue(authFrame.contains("\"token\":\"tok_test\""))
            val ack = approvalMsgReceived.await()
            assertTrue(ack.contains("\"decision\":\"allow_once\""))
            doneDeferred.await()
        }

        val req1 = server.takeRequest()
        val req2 = server.takeRequest()

        assertFalse(req1.path!!.contains("token="))
        assertTrue(req1.path!!.contains("last_event_id=0"))
        assertTrue(req2.path!!.contains("last_event_id=3"))
        assertEquals(listOf("Hello ", "world!"), textEvents)

        wsClient.close()
        collectJob.cancel()
        kotlinx.coroutines.delay(100)
        okClient.dispatcher.executorService.shutdown()
        okClient.connectionPool.evictAll()
    }

    @Test
    fun wsStream_stopsReconnectOn401Unauthorized() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"Unauthorized"}"""))
        val okClient = OkHttpClient()
        val wsClient = WsSessionClient(
            httpClient = okClient,
            baseUrl = server.url("/").toString().trimEnd('/'),
            sessionId = "sess_1",
            token = "expired",
            scope = scope,
        )
        wsClient.connect()
        withTimeout(3000) {
            wsClient.connectionState.filter { it == WsConnectionState.UNAUTHORIZED }.first()
        }
        assertEquals(WsConnectionState.UNAUTHORIZED, wsClient.connectionState.value)
        wsClient.close()
        okClient.dispatcher.executorService.shutdown()
        okClient.connectionPool.evictAll()
    }
}
