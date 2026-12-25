package com.supermarket.core.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

@Serializable private data class Hello(val token: String, val orderId: String)

private const val RETRY_MS = 5_000L
private const val NORMAL_CLOSURE = 1000

/**
 * Where an order is, now and after every change. A lost connection comes back by itself. Each time it first asks in the
 * ordinary way, so nothing that happened in between is missed, even when a network lets no WebSocket through.
 */
fun ApiClient.track(orderId: String): Flow<Tracking> = flow {
    while (true) {
        try {
            emit(shop.tracking(orderId))
            changes(orderId).collect { emit(it) }
        } catch (e: ApiError) {
            // Only waiting can help against a bad connection. An order that is not ours never will be.
            if (e.status in 400..499 && e.status != 401 && e.status != 429) throw e
        }
        delay(RETRY_MS)
    }
}

/** Ends when the connection does. */
private fun ApiClient.changes(orderId: String): Flow<Tracking> = callbackFlow {
    val token = session.accessToken()
    if (token == null) {
        close()
        return@callbackFlow
    }
    val socket = openSocket("api/v1/live/tracking", object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(apiJson.encodeToString(Hello(token, orderId)))
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                trySend(apiJson.decodeFromString<Tracking>(text))
            } catch (_: SerializationException) {
                // From a newer server. The ordinary request says what went wrong, if it is still wrong then.
                close()
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSURE, null)
            close()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            close()
        }
    })
    awaitClose { socket.cancel() }
}.flowOn(Dispatchers.IO)
