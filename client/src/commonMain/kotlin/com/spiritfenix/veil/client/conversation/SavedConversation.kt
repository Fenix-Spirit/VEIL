package com.spiritfenix.veil.client.conversation

import com.spiritfenix.veil.client.base64ToBytes
import com.spiritfenix.veil.client.toBase64
import com.spiritfenix.veil.crypto.Channel
import com.spiritfenix.veil.crypto.ReceivingState
import com.spiritfenix.veil.crypto.SendingState
import com.spiritfenix.veil.protocol.SessionStart
import kotlinx.serialization.Serializable

internal const val CONVERSATION_FORMAT_VERSION = 1

@Serializable
internal class SavedSending(val chainKey: String, val counter: Int)
internal fun SendingState.toSaved() = SavedSending(chainKey.toBase64(), counter)
internal fun SavedSending.toState() = SendingState(chainKey.base64ToBytes(), counter)

@Serializable
internal class SavedReceiving(val chainKey: String, val expected: Int, val skipped: Map<Int, String>)
internal fun ReceivingState.toSaved() = SavedReceiving(chainKey.toBase64(), expected, skipped.mapValues { it.value.toBase64() })
internal fun SavedReceiving.toState() = ReceivingState(chainKey.base64ToBytes(), expected, skipped.mapValues { it.value.base64ToBytes() })

@Serializable
internal class SavedConversation(
	val v: Int = CONVERSATION_FORMAT_VERSION,
	val suiteId: Int,
	val identities: String,
	val start: SessionStart?,
	val sending: Map<Channel, SavedSending>,
	val receiving: Map<Channel, SavedReceiving>,
	val usedPrekeyId: Int? = null,
	val startedByMe: Boolean
)