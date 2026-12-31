package com.spiritfenix.veil.client.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spiritfenix.veil.client.VeilClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

sealed interface ChatsState {
	data object Loading : ChatsState
	data class Ready(val chats: List<Chat>, val online: Boolean) : ChatsState
}

class ChatsViewModel(private val client: VeilClient) : ViewModel() {
    private val _state = MutableStateFlow<ChatsState>(ChatsState.Loading)
	val state: StateFlow<ChatsState> = _state.asStateFlow()

	init {
		viewModelScope.launch {
			combine(client.watchChats(), client.watchConnection()) { chats, online ->
				ChatsState.Ready(chats, online)
			}.collect { _state.value = it }
		}
	}

	suspend fun connect() {
		client.connect() {}
	}
}