package com.spiritfenix.veil.client

import com.spiritfenix.veil.client.Registration.*
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.storage.vault.KeyVault
import io.ktor.client.engine.HttpClientEngine

sealed interface Registration {
	data class Created(val handle: String) : Registration
	data object UsernameTaken : Registration
}

class VeilClient(serverUrl: String, engine: HttpClientEngine, vault: KeyVault) {
	private val keyStore = KeyStore(vault)
	private val api = ServerApi(serverAddress(serverUrl), engine)
	private val suite = checkNotNull(CipherSuites.byId(1))

	suspend fun register(username: String, password: String, termsVersion: Int, ageConfirmed: Boolean): Registration {
		val keys = keyStore.loadOrCreateOwnKeys(suite)
		val registerRequest = RegisterRequest(username, password, keys.toKeyBundle(), termsVersion, ageConfirmed)
		val result = api.register(registerRequest)
		return when (result) {
			is RegisterResult.Registered -> Created(result.session.handle)
			is RegisterResult.UsernameTaken -> UsernameTaken
		}
	}
}