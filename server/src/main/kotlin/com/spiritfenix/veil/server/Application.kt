package com.spiritfenix.veil.server

import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.receive
import io.ktor.server.response.*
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
		module()
	}.start(wait = true)
}

fun Application.module() {
	install(ContentNegotiation){ json(ProtocolJson) }
	install(StatusPages){
		exception<BadRequestException> { call, cause ->
			val root = generateSequence<Throwable>(cause) { it.cause }.last()
			call.application.environment.log.warn("Rejected request: {}", root::class.simpleName)
			call.respond(HttpStatusCode.BadRequest)
		}
		exception<Throwable> { call, cause ->
			call.application.environment.log.error("Unhandled exception: {} {}", cause::class.simpleName, cause.stackTrace.take(3))
			call.respond(HttpStatusCode.InternalServerError)
		}
	}

	routing {
		get("/health") {
			call.respondText("OK")
		}
		post("/v1/auth/register") {
			val registerRequest = call.receive<RegisterRequest>()
			call.respond(HttpStatusCode.Created,AuthResponse("${registerRequest.username}@server","d123","a12345","r12345",9999L))
		}
	}
}