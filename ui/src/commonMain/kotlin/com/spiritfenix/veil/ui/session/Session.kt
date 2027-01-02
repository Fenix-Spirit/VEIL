package com.spiritfenix.veil.ui.session

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.ui.auth.AuthScreen
import com.spiritfenix.veil.ui.chats.ChatsScreen
import com.spiritfenix.veil.ui.components.SkeletonBox
import com.spiritfenix.veil.ui.home.HomeScreen
import kotlinx.coroutines.flow.map

sealed interface SessionState {
	data object Loading : SessionState
	data object LoggedOut : SessionState
	data class LoggedIn(val handle: String) : SessionState
}

fun sessionState(handle: String?): SessionState {
	return when (handle) {
		null -> SessionState.LoggedOut
		else -> SessionState.LoggedIn(handle)
	}
}

@Composable
fun SessionContent(
	state: SessionState,
	loggedOut: @Composable () -> Unit,
	loggedIn: @Composable (handle: String) -> Unit,
) {
	when (state) {
		is SessionState.Loading -> SkeletonBox(Modifier.fillMaxSize())
		is SessionState.LoggedOut -> loggedOut()
		is SessionState.LoggedIn -> loggedIn(state.handle)
	}
}

@Composable
fun Session(client: VeilClient) {
	val state by remember(client) { client.watchLogin().map { sessionState(it) } }
		.collectAsState(initial = SessionState.Loading)
	SessionContent(state = state, loggedOut = { AuthScreen(client) }, loggedIn = { HomeScreen(client) })
}