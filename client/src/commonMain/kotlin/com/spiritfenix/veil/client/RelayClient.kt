package com.spiritfenix.veil.client

import com.spiritfenix.veil.protocol.Ack
import com.spiritfenix.veil.protocol.MessageDeliver

internal class RelayClient(
	private val connection: RelayConnection,
	private val messenger: Messenger,
	private val onIncoming: suspend (MessageDeliver, Incoming) -> Unit,
) {
	private suspend fun deliver(delivery: MessageDeliver) {
		val incoming = messenger.open(delivery)
		if (incoming !is Incoming.AlreadyRead)
			onIncoming(delivery, incoming)
		if (incoming !is Incoming.NeedsUpdate && !delivery.ephemeral) connection.send(Ack(delivery.id))
	}
	suspend fun run() {
		while (true) {
			val delivery = connection.receive() ?: return
			if (delivery is MessageDeliver) deliver(delivery)
		}
	}
}