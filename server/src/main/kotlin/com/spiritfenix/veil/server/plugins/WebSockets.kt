package com.spiritfenix.veil.server.plugins

import com.spiritfenix.veil.protocol.MAX_FRAME_BYTES
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import kotlin.time.Duration.Companion.seconds


fun Application.configureWebSockets() {
	install(WebSockets) {
		pingPeriod = 15.seconds
		timeout = 30.seconds
		maxFrameSize = MAX_FRAME_BYTES.toLong()
	}
}