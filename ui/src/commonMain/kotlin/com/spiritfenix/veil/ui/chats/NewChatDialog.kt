package com.spiritfenix.veil.ui.chats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.spiritfenix.veil.client.chat.NewChat
import com.spiritfenix.veil.ui.components.VeilTextButton
import com.spiritfenix.veil.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun NewChatDialog(error: NewChat?, onStart: (String) -> Unit, onDismiss: () -> Unit) {
	val username = remember { TextFieldState() }

	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text(text = stringResource(Res.string.new_chat))},
		text = {
			Column {
				OutlinedTextField(
					state = username,
					label = { Text(stringResource(Res.string.username)) },
					lineLimits = TextFieldLineLimits.SingleLine,
					isError = error != null,
					shape = MaterialTheme.shapes.small,

				)
				when (error) {
					is NewChat.InvalidUsername -> Text(
						text = stringResource(Res.string.invalid_username),
						modifier = Modifier.testTag("error"),
						color = MaterialTheme.colorScheme.error
					)
					is NewChat.Yourself -> Text(
						text = stringResource(Res.string.chat_with_yourself),
						modifier = Modifier.testTag("error"),
						color = MaterialTheme.colorScheme.error
					)
					else -> {}
				}
			}
		},
		confirmButton = {
			Button(
				onClick = { onStart(username.text.toString()) },
				modifier = Modifier.testTag("start"),
				shape = MaterialTheme.shapes.small,
			) { Text(stringResource(Res.string.start)) }
		},
		dismissButton = {
			VeilTextButton(onClick = onDismiss, modifier = Modifier.testTag("cancel")) {
				Text(stringResource(Res.string.cancel))
			}
		},
	)
}