package com.spiritfenix.veil.server.plugins

import com.spiritfenix.veil.protocol.ProtocolJson
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation

fun Application.configureSerialization() {
	install(ContentNegotiation){ json(ProtocolJson) }
}