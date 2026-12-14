package com.spiritfenix.veil.server.auth

import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlin.uuid.Uuid

fun Route.authRoutes(users: UserRepository, hasher: PasswordHasher, authenticator: Authenticator, issuer: SessionIssuer) {
	post("/v1/auth/register") {
		val registerUser = call.receive<RegisterRequest>()
		val username = normalizeUsername(registerUser.username)
			?: return@post call.respond(HttpStatusCode.BadRequest)
		val hashedPassword = hasher.hash(registerUser.password)
		users.createUser(username, hashedPassword)
			?: return@post call.respond(HttpStatusCode.Conflict)
		call.respond(HttpStatusCode.Created,AuthResponse("$username@server","d123","a12345","r12345",9999L))
	post("/v1/auth/login") {
		val request = call.receive<LoginRequest>()
		val rawDeviceId = request.deviceId
		val device = if (rawDeviceId != null) {
			Uuid.parseOrNull(rawDeviceId) ?: return@post call.respond(HttpStatusCode.BadRequest)
		} else{
			Uuid.random()
		}
		val user = authenticator.authenticate(request.username, request.password) ?: return@post call.respond(HttpStatusCode.Unauthorized)
		val tokens = issuer.issue(user, device)
		call.respond(
			HttpStatusCode.OK,
			authResponse(user, tokens)
		)
	}
}