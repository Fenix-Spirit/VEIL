package com.spiritfenix.veil.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.auth.AuthError
import com.spiritfenix.veil.client.auth.AuthState
import com.spiritfenix.veil.client.auth.AuthViewModel
import com.spiritfenix.veil.protocol.MIN_PASSWORD_LENGTH
import com.spiritfenix.veil.ui.components.SkeletonBox
import com.spiritfenix.veil.ui.components.VeilTextButton
import com.spiritfenix.veil.ui.generated.resources.Res
import com.spiritfenix.veil.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun AuthScreen(client: VeilClient, viewModel: AuthViewModel = koinViewModel { parametersOf(client) }) {
	val state by viewModel.state.collectAsState()
	LaunchedEffect(viewModel) { viewModel.refresh() }
	AuthContent(state, onSubmit = viewModel::submit, onSwitchMode = viewModel::switchMode)
}

@Composable
fun AuthContent(
	state: AuthState,
	onSubmit: (username: String, password: String, repeated: String, ageConfirmed: Boolean) -> Unit,
	onSwitchMode: () -> Unit,
) {
	Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
		Column(
			modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().padding(24.dp),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(12.dp),
		) {
			val state = state as? AuthState.Form ?: return@Column SkeletonBox(Modifier.fillMaxSize())
			val error = when (state.error) {
				AuthError.InvalidUsername -> stringResource(Res.string.invalid_username)
				AuthError.PasswordTooShort -> stringResource(Res.string.password_too_short, MIN_PASSWORD_LENGTH)
				AuthError.PasswordsDiffer -> stringResource(Res.string.invalid_passwords_differ)
				AuthError.AgeNotConfirmed -> stringResource(Res.string.age_not_confirmed)
				AuthError.UsernameTaken -> stringResource(Res.string.username_taken)
				AuthError.WrongCredentials -> stringResource(Res.string.wrong_credentials)
				AuthError.AccountAlreadyOnThisDevice -> stringResource(Res.string.account_already_on_this_device)
				AuthError.NoKeysOnThisDevice -> stringResource(Res.string.no_keys_on_this_device)
				AuthError.OtherAccountOnThisDevice -> stringResource(Res.string.other_account_on_this_device)
				AuthError.ServerUnreachable -> stringResource(Res.string.server_unreachable)
				AuthError.ServerRefused -> stringResource(Res.string.server_refused)
				null -> null
			}
			val username = remember { TextFieldState() }
			val password = remember { TextFieldState() }
			val repeated = remember { TextFieldState() }
			val ageConfirmed = remember { mutableStateOf(false) }

			when  {
				state.registering -> {
					OutlinedTextField(
						modifier = Modifier.fillMaxWidth(),
						shape = MaterialTheme.shapes.small,
						state = username,
						label = { Text(stringResource(Res.string.username)) },
						enabled = !state.working,
						lineLimits = TextFieldLineLimits.SingleLine,
						isError = state.error in listOf(AuthError.InvalidUsername, AuthError.UsernameTaken, AuthError.WrongCredentials)
					)
					OutlinedSecureTextField(
						modifier = Modifier.fillMaxWidth(),
						shape = MaterialTheme.shapes.small,
						state = password,
						label = { Text(stringResource(Res.string.password)) },
						enabled = !state.working,
						isError = state.error in listOf(AuthError.PasswordTooShort, AuthError.WrongCredentials)
					)
					OutlinedSecureTextField(
						modifier = Modifier.fillMaxWidth(),
						shape = MaterialTheme.shapes.small,
						state = repeated,
						label = { Text(stringResource(Res.string.password_confirm)) },
						enabled = !state.working,
						isError = state.error in listOf(AuthError.PasswordsDiffer)
					)
					if (error != null) {
						Text(text = error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error"))
					}
					Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
						Text(modifier = Modifier.weight(1f), text = stringResource(Res.string.age_confirmation))
						Checkbox(
							modifier = Modifier.testTag("age"),
							checked = ageConfirmed.value,
							onCheckedChange = { ageConfirmed.value = it },
							enabled = !state.working,
						)
					}
					Button(
						modifier = Modifier.padding(top = 12.dp).fillMaxWidth().testTag("submit"),
						shape = MaterialTheme.shapes.small,
						onClick = {
							onSubmit(username.text.toString(), password.text.toString(), repeated.text.toString(), ageConfirmed.value)
						},
						enabled = !state.working
					) {
						when {
							state.working -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
							else -> Text(text = stringResource(Res.string.register))
						}
					}
					Spacer(modifier = Modifier.height(16.dp))
					Row(verticalAlignment = Alignment.CenterVertically) {
						Text(text = stringResource(Res.string.change_registration))
						VeilTextButton(onClick = { onSwitchMode() }, enabled = !state.working, modifier = Modifier.testTag("switch")) {
							Text(text = stringResource(Res.string.login))
						}
					}
				}
				else -> {
					OutlinedTextField(
						modifier = Modifier.fillMaxWidth(),
						shape = MaterialTheme.shapes.small,
						state = username,
						label = { Text(stringResource(Res.string.username)) },
						enabled = !state.working,
						lineLimits = TextFieldLineLimits.SingleLine,
						isError = state.error in listOf(AuthError.InvalidUsername, AuthError.UsernameTaken, AuthError.WrongCredentials)
					)
					OutlinedSecureTextField(
						modifier = Modifier.fillMaxWidth(),
						shape = MaterialTheme.shapes.small,
						state = password,
						label = { Text(stringResource(Res.string.password)) },
						enabled = !state.working,
						isError = state.error in listOf(AuthError.PasswordTooShort, AuthError.WrongCredentials)
					)
					if (error != null) {
						Text(text = error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error"))
					}
					Button(
						modifier = Modifier.padding(top = 12.dp).fillMaxWidth().testTag("submit"),
						shape = MaterialTheme.shapes.small,
						onClick = {
							onSubmit(username.text.toString(), password.text.toString(), "", false)
						},
						enabled = !state.working
					) {
						when {
							state.working -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
							else -> Text(text = stringResource(Res.string.login))
						}
					}
					Spacer(modifier = Modifier.height(16.dp))
					Row(verticalAlignment = Alignment.CenterVertically) {
						Text(text = stringResource(Res.string.change_login))
						VeilTextButton(onClick = { onSwitchMode() }, enabled = !state.working, modifier = Modifier.testTag("switch")) {
							Text(text = stringResource(Res.string.register))
						}
					}
				}
			}
		}
	}
}