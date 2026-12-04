package com.spiritfenix.veil.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable


@Serializable
sealed interface ClientFrame {
	val id: String
	val v: Int
}

@Serializable
@SerialName("auth")
data class Auth(
	override val id: String,
	val token: String,
	override val v: Int = PROTOCOL_VERSION
) : ClientFrame {
	override fun toString(): String {
		return "Auth(id=$id, v=$v)"
	}
}

@Serializable
@SerialName("message.send")
data class SendMessage(
	override val id: String,
	val to: String,
	val payload: Payload,
	val ephemeral: Boolean = false,
	override val v: Int = PROTOCOL_VERSION
) : ClientFrame{

	override fun toString(): String {
		return "SendMessage(id=$id, ephemeral=$ephemeral, v=$v)"
	}
}

/**
 * @param id 'id' is the id of the message being acknowledged, not the id of this frame
 */
@Serializable
@SerialName("message.ack")
data class Ack(
	override val id: String,
	override val v: Int = PROTOCOL_VERSION
) : ClientFrame
