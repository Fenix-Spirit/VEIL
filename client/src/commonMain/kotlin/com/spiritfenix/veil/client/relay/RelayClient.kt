package com.spiritfenix.veil.client.relay

import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.conversation.Incoming
import com.spiritfenix.veil.client.conversation.Messenger
import com.spiritfenix.veil.client.conversation.open
import com.spiritfenix.veil.client.net.ConnectionLost
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.protocol.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal class RelayClient(
	private val connection: RelayConnection,
	private val messenger: Messenger,
	private val history: HistoryStore,
	private val answerTimeout: Duration = 10.seconds,
	private val onIncoming: suspend (MessageDeliver, Incoming) -> Unit,
) {
	private val waiting = MutableStateFlow<Map<String, CompletableDeferred<Boolean>>>(emptyMap())

	suspend fun send(message: SendMessage) {
		val answer = CompletableDeferred<Boolean>()
		waiting.update { it + (message.id to answer) }
		try {
			connection.send(message)
			val result = withTimeoutOrNull(answerTimeout) {
				answer.await()
			}
			if (result != true) throw RequestFailed()
		} finally {
			waiting.update { it - message.id }
		}
	}

	private suspend fun deliver(delivery: MessageDeliver) {
		val incoming = messenger.open(delivery, history)
		if (incoming !is Incoming.AlreadyRead)
			onIncoming(delivery, incoming)
		if (incoming !is Incoming.NeedsUpdate && !delivery.ephemeral) connection.send(Ack(delivery.id))
	}
	suspend fun run() {
		try {
			while (true) {
				val frame = connection.receive() ?: return
				when (frame) {
					is MessageDeliver -> deliver(frame)
					is MessageAccepted -> waiting.value[frame.id]?.complete(true)
					is ErrorFrame -> waiting.value[frame.id]?.complete(false)
					is AuthOk, is MessageExpired -> {}
				}
			}
		} finally {
			waiting.value.forEach { it.value.completeExceptionally(ConnectionLost()) }
		}
	}
}