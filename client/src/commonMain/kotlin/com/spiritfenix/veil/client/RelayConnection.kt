package com.spiritfenix.veil.client

import com.spiritfenix.veil.protocol.Auth
import com.spiritfenix.veil.protocol.AuthOk
import com.spiritfenix.veil.protocol.ClientFrame
import com.spiritfenix.veil.protocol.ErrorCode
import com.spiritfenix.veil.protocol.ErrorFrame
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.ServerFrame
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerializationException
import kotlin.uuid.Uuid

internal class RelayConnection(private val session: WebSocketSession) {
	suspend fun send(frame: ClientFrame) {
		val encoded = ProtocolJson.encodeToString(frame)
		try {
			session.send(Frame.Text(encoded))
		} catch (e: Throwable) {
			if (e is CancellationException) {
				currentCoroutineContext().ensureActive()
			}
			throw ConnectionLost()
		}
	}

	suspend fun receive(): ServerFrame? {
		while (true) {
			val frame = session.incoming.receiveCatching().getOrNull() ?: return null
			if (frame !is Frame.Text) continue
			return try {
				ProtocolJson.decodeFromString(ServerFrame.serializer(), frame.readText())
			} catch (e: SerializationException) {
				continue
			}
		}
	}

	suspend fun authenticate(accessToken: String) {
		send(Auth(Uuid.random().toString(),accessToken))
		val response = receive()
		when (response) {
			is AuthOk -> return
			is ErrorFrame -> {
				if (response.code == ErrorCode.UNAUTHENTICATED) throw RequestFailed(401) else throw RequestFailed()
			}
			else -> throw RequestFailed()
		}
	}
	fun close() {
		session.cancel()
	}
}