package com.spiritfenix.veil.ui.unlock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.spiritfenix.veil.client.unlock.MIN_PASSPHRASE_LENGTH
import com.spiritfenix.veil.client.unlock.UnlockError
import com.spiritfenix.veil.client.unlock.UnlockState
import com.spiritfenix.veil.client.unlock.UnlockViewModel
import com.spiritfenix.veil.storage.vault.KeyVault
import com.spiritfenix.veil.ui.components.SkeletonBox
import com.spiritfenix.veil.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun UnlockScreen(viewModel: UnlockViewModel = koinViewModel(), onUnlocked: (KeyVault) -> Unit) {
	val state by viewModel.state.collectAsState()
	UnlockContent(state) { passphrase, repeated ->
		viewModel.submit(passphrase, repeated)
	}
	val current = state
	if (current is UnlockState.Unlocked) {
		LaunchedEffect(current){
			onUnlocked(current.vault)
		}
	}
}

@Composable
fun UnlockContent(state: UnlockState, onSubmit: (String, String) -> Unit) {
	val passphrase = remember { TextFieldState() }
	val repeated = remember { TextFieldState() }

	when (state) {
		is UnlockState.Loading -> SkeletonBox(modifier = Modifier.fillMaxSize())
		is UnlockState.Form -> {
			val creating = state.creating
			val errorMessage = when (state.error) {
				UnlockError.PassphrasesDiffer -> stringResource(Res.string.passphrases_differ)
				UnlockError.WrongPassphrase -> stringResource(Res.string.passphrase_wrong)
				UnlockError.PassphraseTooShort -> stringResource(Res.string.passphrase_too_short, MIN_PASSPHRASE_LENGTH)
				null -> null
			}

			Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
				Column(
					modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().padding(24.dp),
					horizontalAlignment = Alignment.CenterHorizontally,
					verticalArrangement = Arrangement.spacedBy(12.dp),
				) {
					Text(
						modifier = Modifier.padding(bottom = 12.dp),
						text = if (creating) stringResource(Res.string.create_vault) else stringResource(Res.string.unlock_vault),
						style = MaterialTheme.typography.titleLarge
					)
					OutlinedSecureTextField(
						modifier = Modifier.fillMaxWidth(),
						shape = MaterialTheme.shapes.small,
						state = passphrase,
						label = { Text(stringResource(Res.string.passphrase)) },
						enabled = !state.working,
						isError = state.error != null
					)
					if (creating) {
						OutlinedSecureTextField(
							modifier = Modifier.fillMaxWidth(),
							shape = MaterialTheme.shapes.small,
							state = repeated,
							label = { Text(stringResource(Res.string.passphrase_confirm)) },
							enabled = !state.working,
							isError = state.error == UnlockError.PassphrasesDiffer
						)
					}
					if (errorMessage != null) {
						Text(errorMessage, color = MaterialTheme.colorScheme.error)
					}
					Button(
						modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
						shape = MaterialTheme.shapes.small,
						onClick = {
							onSubmit(passphrase.text.toString(), if (creating) repeated.text.toString() else "")
						},
						enabled = !state.working
					) {
						when {
							state.working -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
							creating -> Text(text = stringResource(Res.string.create_vault))
							else -> Text(text = stringResource(Res.string.unlock))
						}
					}
				}
			}
		}
		is UnlockState.Unlocked -> Text("Unlocked")
	}
}