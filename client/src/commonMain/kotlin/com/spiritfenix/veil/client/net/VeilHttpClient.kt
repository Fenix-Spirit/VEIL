package com.spiritfenix.veil.client.net

import com.spiritfenix.veil.protocol.MAX_FRAME_BYTES
import com.spiritfenix.veil.protocol.ProtocolJson
import io.ktor.client.*
import io.ktor.client.engine.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.websocket.*
import io.ktor.serialization.kotlinx.json.*

internal fun veilHttpClient(serverUrl: String, engine: HttpClientEngine): HttpClient {
	return HttpClient(engine) {
		install(ContentNegotiation) { json(ProtocolJson) }
		install(WebSockets) { maxFrameSize = MAX_FRAME_BYTES.toLong() }

		defaultRequest { url(serverUrl) }
	}
}