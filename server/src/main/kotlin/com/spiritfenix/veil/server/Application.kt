package com.spiritfenix.veil.server

import io.ktor.server.application.Application
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun main() {
	val rawPort=System.getenv("PORT")
	val port = if(rawPort == null) 8080 else {
		val parsed = rawPort.toIntOrNull()
		require(parsed != null && parsed in 0..65535) { "Invalid port value: $rawPort" }
		parsed
	}
	embeddedServer(
		Netty,
		port = port
	) {
		module()
	}.start(wait = true)
}

fun Application.module(){
	routing {
		get("/health") {
			call.respondText("OK")
		}
	}
}