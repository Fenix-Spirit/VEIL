package com.spiritfenix.veil.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.storage.vault.KeyVault
import com.spiritfenix.veil.ui.theme.VeilTheme
import com.spiritfenix.veil.ui.unlock.UnlockScreen
import io.ktor.client.engine.HttpClientEngine
import org.koin.compose.koinInject

@Composable
fun App(serverUrl: String) {
	VeilTheme() {
		Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
			var vault by remember { mutableStateOf<KeyVault?>(null) }
			val engine = koinInject<HttpClientEngine>()

			val open = vault
			if (open == null) UnlockScreen(onUnlocked = { vault = it })
			else Session(remember(open) { VeilClient(serverUrl, engine, open) })
		}
	}
}

@Composable
private fun Session(client: VeilClient) {
	Text("Vault open")
}