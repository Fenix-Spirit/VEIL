package com.spiritfenix.veil.server.auth

import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RefreshRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.server.keys.KeyDirectory
import com.spiritfenix.veil.server.keys.isAcceptableBundle
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import java.time.Clock
import java.time.Instant
import kotlin.uuid.Uuid

fun Route.authRoutes(
	users: UserRepository,
	hasher: PasswordHasher,
	authenticator: Authenticator,
	issuer: SessionIssuer,
	sessions: SessionRepository,
	clock: Clock,
	accounts: AccountRegistration,
) {
	post("/v1/auth/register") {
		val registerUser = call.receive<RegisterRequest>()
		val username = normalizeUsername(registerUser.username)
			?: return@post call.respond(HttpStatusCode.BadRequest)
		if (!isAcceptableBundle(registerUser.keyBundle))
			return@post call.respond(HttpStatusCode.BadRequest)
		if (!registerUser.ageConfirmed)
			return@post call.respond(HttpStatusCode.BadRequest)
		if (registerUser.termsVersion != CURRENT_TERMS_VERSION)
			return@post call.respond(HttpStatusCode.BadRequest)
		val hashedPassword = hasher.hash(registerUser.password)
		val user = accounts.register(username, hashedPassword, registerUser.keyBundle, AcceptedTerms(registerUser.termsVersion, clock.instant()))
			?: return@post call.respond(HttpStatusCode.Conflict)
		val tokens = issuer.issue(user,Uuid.random())
		call.respond(HttpStatusCode.Created,authResponse(user, tokens))
	}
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
	post("/v1/auth/refresh") {
		val request = call.receive<RefreshRequest>()
		val tokenHash = tokenHash(request.refreshToken)
		val session = sessions.findByRefreshHash(tokenHash)
			?: return@post call.respond(HttpStatusCode.Unauthorized)
		val now = clock.instant()
		if (session.rotatedAt != null) {
			sessions.revokeFamily(session.familyId, now)
			return@post call.respond(HttpStatusCode.Unauthorized)
		}
		if (!session.isRefreshValid(now))
			return@post call.respond(HttpStatusCode.Unauthorized)
		val user = users.findById(session.userId) ?: return@post call.respond(HttpStatusCode.Unauthorized)
		val tokens = issuer.rotate(session) ?: return@post call.respond(HttpStatusCode.Unauthorized)
		call.respond(
			HttpStatusCode.OK,
			authResponse(user, tokens)
		)
	}
	authenticate("session") {
		post("/v1/auth/logout") {
			val principal = call.principal<SessionPrincipal>()
				?: return@post call.respond(HttpStatusCode.Unauthorized)
			sessions.revoke(principal.sessionId, Instant.now(clock))
			call.respond(HttpStatusCode.NoContent)
		}
	}
}