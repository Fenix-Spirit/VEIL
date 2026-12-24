package com.spiritfenix.veil.client

import io.ktor.http.DEFAULT_PORT
import io.ktor.http.URLBuilder
import io.ktor.http.URLParserException

class InvalidServerAddress : Exception("The server address must start with https://")

private val localName = setOf<String>("localhost", "127.0.0.1", "[::1]")

internal fun serverAddress(input: String): String {
	try {
		val url = URLBuilder(input.trim())
		val scheme = url.protocolOrNull?.name
		val host = url.host
		if (host.isEmpty()) throw InvalidServerAddress()
		if (scheme == "https" || (scheme == "http" && host.lowercase() in localName)) {
			return if (url.port != DEFAULT_PORT) "$scheme://$host:${url.port}" else "$scheme://$host"
		}
		throw InvalidServerAddress()
	} catch (_: URLParserException) {
		throw InvalidServerAddress()
	}
}