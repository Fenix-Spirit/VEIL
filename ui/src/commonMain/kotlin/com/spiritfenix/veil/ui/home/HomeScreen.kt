package com.spiritfenix.veil.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.chat.ChatsViewModel
import com.spiritfenix.veil.ui.chats.ChatsScreen
import com.spiritfenix.veil.ui.conversation.ConversationScreen
import com.spiritfenix.veil.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun HomeScreen(client: VeilClient, chats: ChatsViewModel = koinViewModel { parametersOf(client) }) {
	LaunchedEffect(chats) { chats.connect() }
	var selected by remember { mutableStateOf<String?>(null) }

	HomeContent(
		selected = selected,
		list = { ChatsScreen(client, onOpenChat = { selected = it }) },
		conversation = { contact -> ConversationScreen(client, contact, onBack = { selected = null }) },
	)
}

@Composable
fun HomeContent(
	selected: String?,
	list: @Composable () -> Unit,
	conversation: @Composable (contact: String) -> Unit,
	modifier: Modifier = Modifier.fillMaxSize(),
) {
	BoxWithConstraints(modifier) {
		if (maxWidth >= 600.dp) {
			Row {
				Box(Modifier.width(320.dp)) { list() }
				VerticalDivider()
				Box(Modifier.weight(1f)) {
					if (selected == null) {
						Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
							Text(
								text = stringResource(Res.string.select_chat),
								style = MaterialTheme.typography.bodyLarge,
								color = MaterialTheme.colorScheme.onSurfaceVariant,
								modifier = Modifier.testTag("nothing-selected")
							)
						}
					} else key(selected) { conversation(selected) }
				}
			}
		} else {
			if (selected == null) list() else key(selected) { conversation(selected) }
		}
	}
}