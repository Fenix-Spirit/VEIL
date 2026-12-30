package com.spiritfenix.veil.client.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.protocol.MIN_PASSWORD_LENGTH
import com.spiritfenix.veil.protocol.normalizeUsername
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AuthError { InvalidUsername, PasswordTooShort, PasswordsDiffer, AgeNotConfirmed }

sealed interface AuthState {
	data object Loading : AuthState
	data class Form(
		val registering: Boolean,
		val working: Boolean = false,
		val error: AuthError? = null
	) : AuthState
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
		val form = _state.value as? AuthState.Form ?: return
		if (form.working) return
		_state.value = form.copy(registering = !form.registering, error = null)
	}

	fun submit(username: String, password: String, repeated: String, ageConfirmed: Boolean) {
		val form = _state.value as? AuthState.Form ?: return
		if (form.working) return
		if (form.registering) {
			when {
				normalizeUsername(username) == null -> _state.value = form.copy(error = AuthError.InvalidUsername)
				password.length < MIN_PASSWORD_LENGTH -> _state.value = form.copy(error = AuthError.PasswordTooShort)
				password != repeated -> _state.value = form.copy(error = AuthError.PasswordsDiffer)
				!ageConfirmed -> _state.value = form.copy(error = AuthError.AgeNotConfirmed)
				else -> _state.value = form.copy(working = true, error = null)
			}
		}
	}
}