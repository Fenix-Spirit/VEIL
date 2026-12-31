package com.spiritfenix.veil.client.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spiritfenix.veil.client.VeilClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ChatsState {
	data object Loading : ChatsState
	data class Ready(val chats: List<Chat>) : ChatsState
}

class ChatsViewModel(client: VeilClient) : ViewModel() {
    private val _state = MutableStateFlow<ChatsState>(ChatsState.Loading)
	val state: StateFlow<ChatsState> = _state.asStateFlow()

	init {
		viewModelScope.launch {
			client.watchChats().collect { _state.value = ChatsState.Ready(it) }
		}
	}
}