package com.spiritfenix.veil.server.auth

import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

fun Route.authRoutes(users: UserRepository, hasher: PasswordHasher) {
	post("/v1/auth/register") {
		val registerUser = call.receive<RegisterRequest>()
		val username = normalizeUsername(registerUser.username)
			?: return@post call.respond(HttpStatusCode.BadRequest)
		val hashedPassword = hasher.hash(registerUser.password)
		users.createUser(username, hashedPassword)
			?: return@post call.respond(HttpStatusCode.Conflict)
		call.respond(HttpStatusCode.Created,AuthResponse("$username@server","d123","a12345","r12345",9999L))
	}
}