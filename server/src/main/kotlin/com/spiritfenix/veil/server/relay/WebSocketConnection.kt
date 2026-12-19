package com.spiritfenix.veil.server.relay

import com.spiritfenix.veil.protocol.ServerFrame
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.uuid.Uuid


class WebSocketConnection(
	private val session: DefaultWebSocketServerSession,
	override val sessionId: Uuid,
	override val deviceId: Uuid
) : Connection {
	override suspend fun send(frame: ServerFrame): Boolean {
		return try {
			session.send(Frame.Text(encodeFrame(frame)))
			true
		} catch (e: Exception) {
			if (e is CancellationException) {
				currentCoroutineContext().ensureActive()
			}
			false
		}
	}

	override suspend fun close() {
		session.close(
			CloseReason(CloseReason.Codes.NORMAL, "replaced")
		)
	}
}