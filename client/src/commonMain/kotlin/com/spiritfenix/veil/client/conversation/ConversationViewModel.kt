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
	data class Ready(val messages: List<ChatMessage>, val problem: SendProblem? = null, val returnedText: String? = null) : ConversationState
}
enum class SendProblem { UnknownContact, TextTooLong, UntrustedKeys, NeedsNewerApp, ServerError }
private data class Failure(val problem: SendProblem, val returnedText: String? = null)


class ConversationViewModel(private val client: VeilClient, private val contact: String) : ViewModel() {
	private val _state = MutableStateFlow<ConversationState>(ConversationState.Loading)
	val state: StateFlow<ConversationState> = _state.asStateFlow()
	private val failure = MutableStateFlow<Failure?>(null)

	init {
		viewModelScope.launch {
			combine(client.watchMessages(contact, limit = 50), failure) {messages, fail ->
				ConversationState.Ready(messages, fail?.problem, fail?.returnedText)
			}.collect { _state.value = it }
		}
	}

	fun send(text: String) {
		if (text.isBlank()) return
		viewModelScope.launch {
			val failed = try {
				when (client.send(contact, text)) {
					SendResult.UnknownContact -> Failure(SendProblem.UnknownContact, text)
					SendResult.NeedsNewerApp -> Failure(SendProblem.NeedsNewerApp, text)
					SendResult.TextTooLong -> Failure(SendProblem.TextTooLong, text)
					SendResult.UntrustedKeys -> Failure(SendProblem.UntrustedKeys, text)
					SendResult.Sent, SendResult.AlreadySending -> null
				}
			} catch (e: RequestFailed) {
				Failure(SendProblem.ServerError)
			}
			if (failed != null) failure.value = failed
		}
	}

	fun problemShown() { failure.value = null }
}