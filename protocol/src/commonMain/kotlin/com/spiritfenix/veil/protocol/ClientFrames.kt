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
class Auth(
	override val id: String,
	override val v: Int = PROTOCOL_VERSION,
	val token: String
) : ClientFrame {}

@Serializable
@SerialName("message.send")
class SendMessage(
	override val id: String,
	override val v: Int = PROTOCOL_VERSION,
	val to: String,
	val ephemeral: Boolean = false,
	val payload: Payload
) : ClientFrame {}
