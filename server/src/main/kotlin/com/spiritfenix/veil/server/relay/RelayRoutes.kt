package com.spiritfenix.veil.server.relay

import com.spiritfenix.veil.protocol.*
import com.spiritfenix.veil.server.auth.SessionRepository
import com.spiritfenix.veil.server.auth.principalForToken
import io.ktor.server.routing.Route
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import java.time.Clock
import kotlin.time.Duration

fun encodeFrame(frame: ServerFrame): String {
	return ProtocolJson.encodeToString(
		ServerFrame.serializer(),
		frame
	)
}
private suspend fun DefaultWebSocketServerSession.sendFrame(frame: ServerFrame) {
	send(
		Frame.Text(
			encodeFrame(frame)
		)
	)
}
private suspend fun DefaultWebSocketServerSession.reject(id: String, code: ErrorCode) {
	sendFrame(
		ErrorFrame(id = id, code = code, retryable = false)
	)
	close(
		CloseReason(
			CloseReason.Codes.VIOLATED_POLICY,
			"rejected"
		)
	)
}
private suspend fun DefaultWebSocketServerSession.readFrame(frame: Frame): ClientFrame? {
	if (frame !is Frame.Text) {
		reject(id = "", code = ErrorCode.MALFORMED_FRAME)
		return null
	}
	val cFrame = try {
		ProtocolJson.decodeFromString<ClientFrame>(frame.readText())
	} catch (e: SerializationException) {
		call.application.environment.log.warn("Rejected WebSocket frame: {}",e::class.simpleName)
		reject("", ErrorCode.MALFORMED_FRAME)
		return null
	}
	if (cFrame.v != PROTOCOL_VERSION) {
		reject(cFrame.id, ErrorCode.WRONG_VERSION)
		return null
	}
	return cFrame
}

fun Route.relayRoutes(sessions: SessionRepository, clock: Clock, registry: ConnectionRegistry, authTimeout: Duration) {
	webSocket("/ws") {
		val first = withTimeoutOrNull(authTimeout) { incoming.receiveCatching().getOrNull() } ?: return@webSocket
		val decoded = readFrame(first) ?: return@webSocket
		val auth = decoded as? Auth ?: run {
			reject(decoded.id, ErrorCode.MALFORMED_FRAME)
			return@webSocket
		}
		val principal = principalForToken(sessions, clock, auth.token) ?: run {
			reject(auth.id, ErrorCode.UNAUTHENTICATED)
			return@webSocket
		}
		sendFrame(AuthOk(id = auth.id))
		val connection = WebSocketConnection(
			session = this,
			sessionId = principal.sessionId,
			deviceId = principal.deviceId
		)
		registry.register(principal.userId, connection)?.close()

		try {
			for (frame in incoming) {
				val clientFrame = readFrame(frame) ?: return@webSocket
			}
		} finally {
			registry.unregister(principal.userId, connection)
		}
	}
}