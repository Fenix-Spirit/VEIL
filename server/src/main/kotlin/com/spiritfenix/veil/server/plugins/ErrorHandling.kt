package com.spiritfenix.veil.server.plugins

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.*

fun Application.configureErrorHandling() {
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
}