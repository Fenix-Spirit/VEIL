package com.spiritfenix.veil.server

import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.UserRepository
import com.spiritfenix.veil.server.auth.authRoutes
import com.spiritfenix.veil.server.health.healthRoutes
import com.spiritfenix.veil.server.plugins.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.routing.*

fun main() {
	val rawPort = System.getenv("PORT")
	val port = if (rawPort == null) 8080 else {
		val parsed = rawPort.toIntOrNull()
		require(parsed != null && parsed in 0..65535) { "Invalid port value: $rawPort" }
		parsed
	}
	embeddedServer(
		Netty,
		port = port
	) {
		module(InMemoryUserRepository())
	}.start(wait = true)
}

fun Application.module(users: UserRepository) {
	configureSerialization()
	configureErrorHandling()

	routing {
		healthRoutes()
		authRoutes(users)
	}
}