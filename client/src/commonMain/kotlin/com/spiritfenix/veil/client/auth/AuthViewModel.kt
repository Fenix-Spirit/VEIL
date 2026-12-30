package com.spiritfenix.veil.client.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spiritfenix.veil.client.VeilClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch


sealed interface AuthState {
	data object Loading : AuthState
	data class Form(val registering: Boolean) : AuthState
}

class AuthViewModel(private val client: VeilClient) : ViewModel() {
	private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
	val state = _state.asStateFlow()

	init {
		viewModelScope.launch {
			_state.value = if (client.hasAccount()) {
				AuthState.Form(registering = false)
			} else AuthState.Form(registering = true)
		}
	}

	fun switchMode() {
		if (_state.value is AuthState.Form) {
			_state.value = AuthState.Form(registering = !(_state.value as AuthState.Form).registering)
		}
	}
}