package com.spiritfenix.veil.client.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spiritfenix.veil.client.Login
import com.spiritfenix.veil.client.Registration
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.protocol.CURRENT_TERMS_VERSION
import com.spiritfenix.veil.protocol.MIN_PASSWORD_LENGTH
import com.spiritfenix.veil.protocol.normalizeUsername
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AuthError {
	InvalidUsername,
	PasswordTooShort,
	PasswordsDiffer,
	AgeNotConfirmed,
	UsernameTaken,
	WrongCredentials,
	AccountAlreadyOnThisDevice,
	NoKeysOnThisDevice,
	OtherAccountOnThisDevice,
	ServerUnreachable,
	ServerRefused
}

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
		refresh()
	}

	private suspend fun register(username: String, password: String): AuthError? {
		val result = client.register(username, password, CURRENT_TERMS_VERSION, true)
		return when (result) {
			is Registration.UsernameTaken -> AuthError.UsernameTaken
			is Registration.AccountAlreadyOnThisDevice -> AuthError.AccountAlreadyOnThisDevice
			is Registration.Created -> null
		}
	}

	private suspend fun login(username: String, password: String): AuthError? {
		val result = client.login(username, password)
		return when (result) {
			is Login.NoKeysOnThisDevice -> AuthError.NoKeysOnThisDevice
			is Login.WrongCredentials -> AuthError.WrongCredentials
			is Login.OtherAccountOnThisDevice -> AuthError.OtherAccountOnThisDevice
			is Login.LoggedIn -> null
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
				normalizeUsername(username) == null -> {
					_state.value = form.copy(error = AuthError.InvalidUsername)
					return
				}
				password.length < MIN_PASSWORD_LENGTH -> {
					_state.value = form.copy(error = AuthError.PasswordTooShort)
					return
				}
				password != repeated -> {
					_state.value = form.copy(error = AuthError.PasswordsDiffer)
					return
				}
				!ageConfirmed -> {
					_state.value = form.copy(error = AuthError.AgeNotConfirmed)
					return
				}
			}
		}
		_state.value = form.copy(working = true, error = null)
		viewModelScope.launch {
			val error = try {
				if (form.registering) register(username, password) else login(username, password)
			} catch (e: RequestFailed) {
				when {
					e.status == null -> AuthError.ServerUnreachable
					else -> AuthError.ServerRefused
				}
			}
			_state.value = form.copy(error = error)
		}
	}

	fun refresh() {
		viewModelScope.launch {
			_state.value = if (client.hasAccount()) {
				AuthState.Form(registering = false)
			} else AuthState.Form(registering = true)
		}
	}
}