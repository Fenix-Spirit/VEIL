package com.spiritfenix.veil.client

import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.storage.vault.KeyVault
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface Registration {
	data class Created(val handle: String) : Registration
	data object UsernameTaken : Registration
}

class VeilClient(serverUrl: String, engine: HttpClientEngine, vault: KeyVault) {
	private val keyStore = KeyStore(vault)
	private val api = ServerApi(serverAddress(serverUrl), engine)
	private val suite = checkNotNull(CipherSuites.byId(1))
	private val session = MutableStateFlow<AuthResponse?>(null)
	private val messenger = Messenger(keyStore, ConversationStore(vault))

	suspend fun register(username: String, password: String, termsVersion: Int, ageConfirmed: Boolean): Registration {
		val keys = keyStore.loadOrCreateOwnKeys(suite)
		val registerRequest = RegisterRequest(username, password, keys.toKeyBundle(), termsVersion, ageConfirmed)
		val result = api.register(registerRequest)
		return when (result) {
			is RegisterResult.Registered -> {
				session.value = result.session
				Registration.Created(result.session.handle)
			}
			is RegisterResult.UsernameTaken -> Registration.UsernameTaken
		}
	}

	suspend fun connect(onMessage: suspend (ReceivedMessage) -> Unit) {
		val session = checkNotNull(session.value) { "Register before connecting" }
		val connection = api.openRelay(session.accessToken)
		try {
			RelayClient(connection, messenger) { delivery, incoming ->
				incoming.toReceived(delivery)?.let { onMessage(it) }
			}.run()
		} finally {
			connection.close()
		}
	}
}