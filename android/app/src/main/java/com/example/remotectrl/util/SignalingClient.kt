package com.example.remotectrl.util

import okhttp3.*
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 与信令/中继服务器之间的 WebSocket 连接封装。
 * 修改 SERVER_URL 为你自己部署的服务器地址。
 */
object ServerConfig {
    // TODO: 部署服务器后,把这里改成你自己的地址,例如 "wss://your-domain.com"
    const val SERVER_URL = "wss://your-server-domain.example.com"
}

class SignalingClient(
    onJsonMessage: (JSONObject) -> Unit,
    onBinaryMessage: (ByteString) -> Unit = {},
    onOpen: () -> Unit = {},
    onClosed: () -> Unit = {},
    onFailure: (Throwable) -> Unit = {}
) {
    // 用 var 而不是 val, 这样连接建立后, 后续的 Activity(例如 ViewerActivity)
    // 可以接管/替换消息回调, 而不需要重新建立 WebSocket 连接。
    var onJsonMessage: (JSONObject) -> Unit = onJsonMessage
    var onBinaryMessage: (ByteString) -> Unit = onBinaryMessage
    var onOpen: () -> Unit = onOpen
    var onClosed: () -> Unit = onClosed
    var onFailure: (Throwable) -> Unit = onFailure

    private var webSocket: WebSocket? = null
    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    fun connect() {
        val request = Request.Builder().url(ServerConfig.SERVER_URL).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                onOpen()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    onJsonMessage(JSONObject(text))
                } catch (_: Exception) {
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                onBinaryMessage(bytes)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onClosed()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onFailure(t)
            }
        })
    }

    fun send(json: JSONObject) {
        webSocket?.send(json.toString())
    }

    fun sendBinary(bytes: ByteString) {
        webSocket?.send(bytes)
    }

    fun close() {
        webSocket?.close(1000, "客户端主动断开")
        client.dispatcher.executorService.shutdown()
    }
}
