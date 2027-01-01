package com.spiritfenix.veil.client.conversation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.chat.ChatMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ConversationState {
    data object Loading	: ConversationState
	data class Ready(val messages: List<ChatMessage>) : ConversationState
}

class ConversationViewModel(private val client: VeilClient, private val contact: String) : ViewModel() {
	private val _state = MutableStateFlow<ConversationState>(ConversationState.Loading)
	val state: StateFlow<ConversationState> = _state.asStateFlow()

	init {
		viewModelScope.launch {
			client.watchMessages(contact, limit = 50).collect { messages ->
				_state.value = ConversationState.Ready(messages)
			}
		}
	}
}