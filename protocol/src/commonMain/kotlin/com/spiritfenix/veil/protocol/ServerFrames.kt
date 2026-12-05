package com.spiritfenix.veil.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface ServerFrame {
	val id: String
	val v: Int
}

/**
 * @param id 'id' is the id of the auth frame being validated
 */
@Serializable
@SerialName("auth.ok")
data class AuthOk(
	override val id: String,
	override val v: Int = PROTOCOL_VERSION
) : ServerFrame

/**
 * @param id 'id' is the id of the message being accepted
 */
@Serializable
@SerialName("message.accepted")
data class MessageAccepted(
	override val id: String,
	override val v: Int = PROTOCOL_VERSION
) : ServerFrame

/**
 * @param id 'id' is the id of the message.send
 * @param from 'from' is a deliberate metadata leak that sealed sender would remove;
 * @param timestampMillis'timestampMillis' is the server's time in epoch milliseconds, informational only, since order comes from the ratchet counter;
 * @param ephemeral 'ephemeral' explains what the flag lets the client skip.
 * @see SendMessage
 */
@Serializable
@SerialName("message.deliver")
data class MessageDeliver(
	override val id: String,
	val from: String,
	val timestampMillis: Long,
	val payload: Payload,
	val ephemeral: Boolean,
	override val v: Int = PROTOCOL_VERSION
) : ServerFrame {
	override fun toString(): String {
		return "MessageDeliver(id=$id, timestampMillis=$timestampMillis, ephemeral=$ephemeral, v=$v)"
	}
}

/**
 * @param id 'id' here is the one from expired message
 *
 * this happens after the 14-day period where the message is stored in the server
 */
@Serializable
@SerialName("message.expired")
data class MessageExpired(
	override val id: String,
	override val v: Int = PROTOCOL_VERSION
) : ServerFrame

/**
 * @param id 'id' here is the id of the frame that caused this error. If the frame could not be parsed there is no id, so this is the empty string.
 */
@Serializable
@SerialName("error")
data class ErrorFrame(
	override val id: String,
	val code: ErrorCode = ErrorCode.UNKNOWN_ERROR,
	val retryable: Boolean,
	override val v: Int = PROTOCOL_VERSION
) : ServerFrame
