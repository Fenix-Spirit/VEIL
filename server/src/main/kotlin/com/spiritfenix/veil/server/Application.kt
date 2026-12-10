package com.spiritfenix.veil.server

import io.ktor.server.application.Application
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun main() {
}

fun Application.module(){
	routing {
		get("/health") {
			call.respondText("OK")
		}
	}
}