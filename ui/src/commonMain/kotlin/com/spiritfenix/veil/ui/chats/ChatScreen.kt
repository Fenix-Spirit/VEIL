package com.spiritfenix.veil.ui.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.chat.Chat
import com.spiritfenix.veil.client.chat.ChatsState
import com.spiritfenix.veil.client.chat.ChatsViewModel
import com.spiritfenix.veil.client.chat.NewChat
import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.ui.components.SkeletonBox
import com.spiritfenix.veil.ui.generated.resources.*
import com.spiritfenix.veil.ui.theme.VeilTheme
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZoneContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.time.Clock

@Composable
fun ChatsScreen(client: VeilClient, viewModel: ChatsViewModel = koinViewModel { parametersOf(client) }) {
	LaunchedEffect(viewModel) { viewModel.connect() }
	val state by viewModel.state.collectAsState()
	var asking by remember { mutableStateOf(false) }
	var error by remember { mutableStateOf<NewChat?>(null) }
	val scope = rememberCoroutineScope()
	ChatsContent(
		state = state,
		onOpenChat = {},
		onNewChat = {
			error = null
			asking = true
		},
	)

	if (asking) {
		NewChatDialog(
			error = error,
			onStart = { typed ->
				scope.launch {
					val result = viewModel.newChat(typed)
					if (result is NewChat.Open) asking = false else error = result
				}
			},
			onDismiss = { asking = false },
		)
	}
}

@Composable
fun ChatsContent(state: ChatsState, onOpenChat: (contact: String) -> Unit, onNewChat: () -> Unit) {
	Box(Modifier.fillMaxSize()) {
		Column(){
			when(state){
				is ChatsState.Loading -> {
					repeat(6) {
						SkeletonBox(Modifier.fillMaxWidth().height(64.dp))
					}
				}
				is ChatsState.Ready -> {
					if (!state.online) ConnectingBanner()
					val chats = state.chats
					if (chats.isNotEmpty()) {
						LazyColumn {
							items(chats, key = { it.contact }) { chat ->
								ChatRow(chat, onClick = { onOpenChat(chat.contact) })
							}
						}
					} else {
						Box(Modifier.fillMaxSize().testTag("empty"), contentAlignment = Alignment.Center) {
							Text(
								stringResource(Res.string.no_chats),
								style = MaterialTheme.typography.bodyLarge,
								color = MaterialTheme.colorScheme.onSurfaceVariant,
							)
						}
					}
				}
			}
		}
		FloatingActionButton(
			onClick = onNewChat,
			modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("newChat")
		) {
			Icon(
				painterResource(Res.drawable.add),
				contentDescription = stringResource(Res.string.new_chat),
			)
		}
	}
}

@Composable
private fun ChatRow(chat: Chat, onClick: () -> Unit) {
	val name = chat.contact.substringBefore('@')
	val lastMessage = (chat.lastMessage.content as? MessageContent.Text)?.text ?: ""
	Surface(
		onClick = onClick,
		modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag("chat"),
		shape = MaterialTheme.shapes.medium,
		color = MaterialTheme.colorScheme.background,
	) {
		Row(
			modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(12.dp)
		) {
			Box(
				Modifier.size(44.dp)
					.clip(VeilTheme.chatTokens.avatarShape)
					.background(MaterialTheme.colorScheme.secondaryContainer),
				contentAlignment = Alignment.Center,
			) {
				Text(name.take(1).uppercase())
			}

			Column(Modifier.weight(1f)) {
				Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(lastMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}

			Column(
				horizontalAlignment = Alignment.End
			) {
				Text(
					text = chatTime(
						chat.lastMessage.timestampMillis,
						Clock.System.now().toEpochMilliseconds(),
						TimeZoneContext.System.currentTimeZone()
					),
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
				if (chat.unread > 0) {
					Box(
						modifier = Modifier
							.size(16.dp)
							.clip(CircleShape)
							.background(VeilTheme.colors.attention),
						contentAlignment = Alignment.Center,
					) {
						Text(
							text = chat.unread.toString(),
							style = MaterialTheme.typography.labelSmall,
							color = VeilTheme.colors.textOnAttention,
							modifier = Modifier.testTag("unread")
						)
					}
				}
			}
		}
	}
}

@Composable
private fun ConnectingBanner() {
	Surface(Modifier.fillMaxWidth().testTag("offline")) {
		Row(
			Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(8.dp),
		) {
			CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
			Text(
				stringResource(Res.string.connecting),
				style = MaterialTheme.typography.bodySmall,
				color = MaterialTheme.colorScheme.onSurfaceVariant,
			)
		}
	}
}