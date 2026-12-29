package com.spiritfenix.veil.client.unlock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spiritfenix.veil.storage.vault.BlobStorage
import com.spiritfenix.veil.storage.vault.PassphraseKeyVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UnlockState {
    object Loading : UnlockState
    data class Form(val creating: Boolean) : UnlockState
}

class UnlockViewModel(private val storage: BlobStorage) : ViewModel() {
	private val _state = MutableStateFlow<UnlockState>(UnlockState.Loading)
	val state: StateFlow<UnlockState> = _state.asStateFlow()

	init {
		viewModelScope.launch {
			val exists = PassphraseKeyVault.exists(storage)
			_state.value = UnlockState.Form(creating = !exists)
		}
	}
}