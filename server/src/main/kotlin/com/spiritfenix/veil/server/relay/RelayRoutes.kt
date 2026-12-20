package com.spiritfenix.veil.server.relay

import com.spiritfenix.veil.protocol.*
import com.spiritfenix.veil.server.auth.SessionRepository
import com.spiritfenix.veil.server.auth.UserRepository
import com.spiritfenix.veil.server.auth.handleFromUsername
import com.spiritfenix.veil.server.auth.principalForToken
import com.spiritfenix.veil.server.auth.usernameFromHandle
import io.ktor.server.routing.Route
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import java.time.Clock
import kotlin.time.Duration
import kotlin.uuid.Uuid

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

fun Route.relayRoutes(sessions: SessionRepository, clock: Clock, registry: ConnectionRegistry, users: UserRepository, queue: MessageQueue, authTimeout: Duration) {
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
			val user = users.findById(principal.userId) ?: return@webSocket
			val handle = handleFromUsername(user.username)
			val userCache = mutableMapOf<Uuid, String?>()
			for (message in queue.pending(principal.userId)) {
				val fromUsername = userCache.getOrPut(message.senderId) {
					users.findById(message.senderId)?.username
				}
				if (fromUsername == null){
					queue.acknowledge(principal.userId, message.id)
					continue
				}
				sendFrame(
					MessageDeliver(
						id = message.id.toString(),
						from = handleFromUsername(fromUsername),
						timestampMillis = message.receivedAt.toEpochMilli(),
						payload = message.payload,
						ephemeral = false
					)
				)
			}

			for (frame in incoming) {
				val clientFrame = readFrame(frame) ?: return@webSocket
				when (clientFrame) {
					is SendMessage -> {
						val id = Uuid.parseOrNull(clientFrame.id) ?: run {
							reject(clientFrame.id, ErrorCode.MALFORMED_FRAME)
							return@webSocket
						}
						val recipient = users.findUser(usernameFromHandle(clientFrame.to) ?: run {
							sendFrame(MessageAccepted(clientFrame.id))
							continue
						}) ?: run {
							sendFrame(MessageAccepted(clientFrame.id))
							continue
						}
						val time = clock.instant()
						val message = MessageDeliver(
							id = clientFrame.id,
							from = handle,
							timestampMillis = time.toEpochMilli(),
							payload = clientFrame.payload,
							ephemeral = clientFrame.ephemeral
						)
						if (clientFrame.ephemeral) {
							sendFrame(MessageAccepted(clientFrame.id))
							registry.find(recipient.uuid)?.send(message)
							continue
						}
						val queueRes = queue.enqueue(QueuedMessage(
							id = id,
							senderId = principal.userId,
							recipientId = recipient.uuid,
							payload = clientFrame.payload,
							receivedAt = time
						))
						when (queueRes) {
							EnqueueResult.STORED -> {
								sendFrame(MessageAccepted(clientFrame.id))
								registry.find(recipient.uuid)?.send(message)
							}
							EnqueueResult.DUPLICATE -> sendFrame(MessageAccepted(clientFrame.id))
							EnqueueResult.FULL -> sendFrame(ErrorFrame(clientFrame.id, ErrorCode.TOO_MANY_REQUESTS, retryable = true))
						}
					}
					is Ack -> {
						val id = Uuid.parseOrNull(clientFrame.id) ?: run {
							reject(clientFrame.id, ErrorCode.MALFORMED_FRAME)
							return@webSocket
						}
						queue.acknowledge(principal.userId, id)
					}
					else -> {
						reject(clientFrame.id, ErrorCode.MALFORMED_FRAME)
						return@webSocket
					}
				}
			}
		} finally {
			registry.unregister(principal.userId, connection)
		}
	}
}