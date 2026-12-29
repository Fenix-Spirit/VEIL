package com.spiritfenix.veil.client.unlock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spiritfenix.veil.storage.vault.BlobStorage
import com.spiritfenix.veil.storage.vault.KeyVault
import com.spiritfenix.veil.storage.vault.PassphraseKeyVault
import com.spiritfenix.veil.storage.vault.WrongPassphraseException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

const val MIN_PASSPHRASE_LENGTH = 12

enum class UnlockError { PassphrasesDiffer, WrongPassphrase, PassphraseTooShort }

sealed interface UnlockState {
    data object Loading : UnlockState
    data class Form(
		val creating: Boolean,
		val working: Boolean = false,
		val error: UnlockError? = null
	) : UnlockState
	data class Unlocked(val vault: KeyVault) : UnlockState
}

class UnlockViewModel(
	private val storage: BlobStorage,
	private val iterations: Int = 600_000
) : ViewModel() {
	private val _state = MutableStateFlow<UnlockState>(UnlockState.Loading)
	val state: StateFlow<UnlockState> = _state.asStateFlow()

	init {
		viewModelScope.launch {
			val exists = PassphraseKeyVault.exists(storage)
			_state.value = UnlockState.Form(creating = !exists)
		}
	}

	fun submit(passphrase: String, repeated: String) {
		val form = _state.value as? UnlockState.Form ?: return
		if (form.working) return
		if ( form.creating && passphrase.length < MIN_PASSPHRASE_LENGTH) {
			_state.value = form.copy(error = UnlockError.PassphraseTooShort)
			return
		}
		if (form.creating && passphrase != repeated) {
			_state.value = form.copy(error = UnlockError.PassphrasesDiffer)
			return
		}
		_state.value = form.copy(working = true, error = null)
		viewModelScope.launch {
			try {
				_state.value = UnlockState.Unlocked(PassphraseKeyVault.open(storage, passphrase, iterations))
			} catch (e: WrongPassphraseException) {
				_state.value = form.copy(working = false, error = UnlockError.WrongPassphrase)
			}
		}
	}
}