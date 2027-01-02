package com.spiritfenix.veil.client.conversation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spiritfenix.veil.client.SendResult
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.chat.ChatMessage
import com.spiritfenix.veil.client.net.RequestFailed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

sealed interface ConversationState {
    data object Loading	: ConversationState
	data class Ready(
		val messages: List<ChatMessage>,
		val problem: SendProblem? = null,
		val returnedText: String? = null,
		val online: Boolean = false
	) : ConversationState
}
enum class SendProblem { UnknownContact, TextTooLong, UntrustedKeys, NeedsNewerApp, ServerError }
private data class Failure(val problem: SendProblem, val returnedText: String? = null)


class ConversationViewModel(private val client: VeilClient, private val contact: String) : ViewModel() {
	private val _state = MutableStateFlow<ConversationState>(ConversationState.Loading)
	val state: StateFlow<ConversationState> = _state.asStateFlow()
	private val failure = MutableStateFlow<Failure?>(null)

	init {
		viewModelScope.launch {
			combine(client.watchMessages(contact, limit = 50), failure, client.watchConnection()) {messages, fail, online ->
				ConversationState.Ready(messages, fail?.problem, fail?.returnedText, online)
			}.collect { _state.value = it }
		}
	}

	private fun attempt(text: String?, call: suspend () -> SendResult) {
		viewModelScope.launch {
			val failed = try {
				when (call()) {
					SendResult.UnknownContact -> Failure(SendProblem.UnknownContact, text)
					SendResult.NeedsNewerApp -> Failure(SendProblem.NeedsNewerApp)
					SendResult.TextTooLong -> Failure(SendProblem.TextTooLong, text)
					SendResult.UntrustedKeys -> Failure(SendProblem.UntrustedKeys)
					SendResult.Sent, SendResult.AlreadySending -> null
				}
			} catch (e: RequestFailed) {
				Failure(SendProblem.ServerError)
			}
			if (failed != null) failure.value = failed
		}
	}

	fun send(text: String) {
		if (text.isBlank()) return
		attempt(text) { client.send(contact, text) }
	}

	fun sendAgain(messageId: String) {
		val message = (_state.value as? ConversationState.Ready)?.messages?.find { it.id == messageId }
		val text = (message?.content as? MessageContent.Text)?.text
		attempt(text) { client.sendAgain(contact, messageId) }
	}

	fun problemShown() { failure.value = null }

	fun markAsRead() {
		viewModelScope.launch {
			client.markAsRead(contact)
		}
	}
}