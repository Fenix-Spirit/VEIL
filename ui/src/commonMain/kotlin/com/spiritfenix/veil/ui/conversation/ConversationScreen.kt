package com.spiritfenix.veil.ui.conversation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.chat.ChatMessage
import com.spiritfenix.veil.client.chat.MessageState
import com.spiritfenix.veil.client.conversation.ConversationState
import com.spiritfenix.veil.client.conversation.ConversationViewModel
import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.client.conversation.SendProblem
import com.spiritfenix.veil.ui.components.ConnectingBanner
import com.spiritfenix.veil.ui.components.VeilTextButton
import com.spiritfenix.veil.ui.generated.resources.*
import com.spiritfenix.veil.ui.theme.VeilTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun ConversationScreen(
	client: VeilClient,
	contact: String,
	onBack: () -> Unit,
	viewModel: ConversationViewModel = koinViewModel(key = contact) { parametersOf(client, contact) },
) {
	val state by viewModel.state.collectAsState()
	val focused = LocalWindowInfo.current.isWindowFocused
	val messages = (state as? ConversationState.Ready)?.messages
	LaunchedEffect(focused, messages) { if (focused) viewModel.markAsRead() }
	ConversationContent(contact, state, viewModel::send, viewModel::sendAgain, viewModel::problemShown, onBack)
}

@Composable
fun ConversationContent(
	contact: String,
	state: ConversationState,
	onSend: (String) -> Unit,
	onRetry: (String) -> Unit,
	onProblemShown: () -> Unit,
	onBack: () -> Unit
) {
	val field = remember { TextFieldState() }
	val ready = state as? ConversationState.Ready

	LaunchedEffect(ready?.returnedText) {
		ready?.returnedText?.let { field.setTextAndPlaceCursorAtEnd(it) }
	}

	Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
		Column {
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(8.dp)
			) {
				IconButton(onClick = onBack, modifier = Modifier.testTag("back")) {
					Icon(
						painter = painterResource(Res.drawable.back),
						contentDescription = stringResource(Res.string.back),
					)
				}
				Box(
					Modifier.size(44.dp)
						.clip(VeilTheme.chatTokens.avatarShape)
						.background(MaterialTheme.colorScheme.secondaryContainer),
					contentAlignment = Alignment.Center,
				) {
					Text(contact.take(1).uppercase())
				}
				Text(
					text = contact,
				)
			}
			if (ready?.online == false) ConnectingBanner()
			ready?.problem?.let { ProblemBanner(it, onProblemShown) }
			LazyColumn(
				modifier = Modifier.weight(1f).fillMaxWidth(),
				reverseLayout = true,
				contentPadding = PaddingValues(12.dp),
				verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
			) {
				items(ready?.messages.orEmpty().asReversed(), key = { it.id }) { MessageBubble(it, onRetry) }
			}
			InputBar(field, onSend)
		}
	}
}

@Composable
private fun MessageBubble(message: ChatMessage, onRetry: (String) -> Unit) {
	val mine = message.state != MessageState.RECEIVED
	val tokens = VeilTheme.chatTokens
	Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
		Surface(
			modifier = Modifier.widthIn(max = 320.dp).testTag("message"),
			shape = if (mine) tokens.outgoingMessageBubble else tokens.incomingMessageBubble,
			color = if (mine) MaterialTheme.colorScheme.primary else VeilTheme.colors.raised,
			shadowElevation = tokens.bubbleShadowElevation,
		) {
			val text = (message.content as? MessageContent.Text)?.text ?: stringResource(Res.string.unreadable)
			Text(text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
		}
		if (message.state == MessageState.NOT_SENT) {
			VeilTextButton(
				modifier = Modifier.testTag("retry"),
				onClick = { onRetry(message.id) },
			) {
				Text(stringResource(Res.string.retry))
			}
		}
	}
}

@Composable
private fun InputBar(field: TextFieldState, onSend: (String) -> Unit) {
	val tokens = VeilTheme.chatTokens
	Surface(
		modifier = Modifier.fillMaxWidth().padding(tokens.inputBarMargin),
		shape = tokens.inputBarShape,
		color = VeilTheme.colors.raised,
		shadowElevation = tokens.inputBarShadowElevation,
	) {
		Row(Modifier.padding(4.dp), verticalAlignment = Alignment.Bottom) {
			TextField(
				state = field,
				modifier = Modifier.weight(1f),
				placeholder = { Text(stringResource(Res.string.message_hint)) },
				lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
				colors = TextFieldDefaults.colors(
					focusedContainerColor = Color.Transparent,
					unfocusedContainerColor = Color.Transparent,
					focusedIndicatorColor = Color.Transparent,
					unfocusedIndicatorColor = Color.Transparent,
				),
			)
			IconButton(
				onClick = { onSend(field.text.toString()); field.clearText() },
				enabled = field.text.isNotBlank(),
				modifier = Modifier.testTag("send"),
			) {
				Icon(painterResource(Res.drawable.send), contentDescription = stringResource(Res.string.send))
			}
		}
	}
}

@Composable
private fun ProblemBanner(problem: SendProblem, onDismiss: () -> Unit) {
	val message = when (problem) {
		SendProblem.UnknownContact -> Res.string.problem_unknown_contact
		SendProblem.TextTooLong -> Res.string.problem_too_long
		SendProblem.UntrustedKeys -> Res.string.problem_untrusted_keys
		SendProblem.NeedsNewerApp -> Res.string.problem_newer_app
		SendProblem.ServerError -> Res.string.problem_server
	}
	Surface(
		modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag("problem"),
		shape = MaterialTheme.shapes.medium,
		color = VeilTheme.colors.raised,
	) {
		Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(
				stringResource(message),
				Modifier.weight(1f).padding(vertical = 8.dp),
				style = MaterialTheme.typography.bodySmall,
				color = MaterialTheme.colorScheme.error,
			)
			VeilTextButton(onClick = onDismiss, modifier = Modifier.testTag("dismiss")) {
				Text(stringResource(Res.string.dismiss))
			}
		}
	}
}