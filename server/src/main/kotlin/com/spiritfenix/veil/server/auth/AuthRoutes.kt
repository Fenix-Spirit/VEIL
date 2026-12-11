package com.spiritfenix.veil.server.auth

import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

fun Route.authRoutes() {
	post("/v1/auth/register") {
		val registerRequest = call.receive<RegisterRequest>()
		call.respond(HttpStatusCode.Created,AuthResponse("${registerRequest.username}@server","d123","a12345","r12345",9999L))
	}
}