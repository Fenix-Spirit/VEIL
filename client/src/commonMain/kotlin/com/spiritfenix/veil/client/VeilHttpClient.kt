package com.spiritfenix.veil.client

import com.spiritfenix.veil.protocol.ProtocolJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.serialization.kotlinx.json.json

internal fun veilHttpClient(serverUrl: String, engine: HttpClientEngine): HttpClient {
	return HttpClient(engine) {
		install(ContentNegotiation) { json(ProtocolJson) }

		defaultRequest { url(serverUrl) }
	}
}