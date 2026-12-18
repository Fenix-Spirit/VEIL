package com.spiritfenix.veil.server.keys

import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.PrekeyCountResponse
import com.spiritfenix.veil.protocol.restdtos.keys.ReplenishPrekeysRequest
import com.spiritfenix.veil.server.auth.SERVER_NAME
import com.spiritfenix.veil.server.auth.SessionPrincipal
import com.spiritfenix.veil.server.auth.UserRepository
import com.spiritfenix.veil.server.auth.usernameFromHandle
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.*

fun Route.keysRoutes(keys: KeyDirectory,users: UserRepository) {
	authenticate("session") {
		get("/v1/keys/{handle}") {
			val handle = call.parameters["handle"] ?: return@get call.respond(HttpStatusCode.NotFound)
			val username = usernameFromHandle(handle) ?: return@get call.respond(HttpStatusCode.NotFound)
			val user = users.findUser(username) ?: return@get call.respond(HttpStatusCode.NotFound)
			val bundle = keys.fetch(user.uuid) ?: return@get call.respond(HttpStatusCode.NotFound)
			call.respond(
				HttpStatusCode.OK,
				FetchedKeyBundle(
					"$username@$SERVER_NAME",
					bundle.identitySigningKey,
					bundle.identityAgreementKey,
					bundle.identityAgreementSignature,
					bundle.signedPrekey,
					bundle.oneTimePrekeys.firstOrNull(),
					bundle.suite
				)
			)
		}
	}
	authenticate("session") {
		put("/v1/keys/prekeys") {
			val request = call.receive<ReplenishPrekeysRequest>()
			val principal = call.principal<SessionPrincipal>()
				?: return@put call.respond(HttpStatusCode.Unauthorized)
			if (!isAcceptablePrekeys(request.oneTimePrekeys))
				return@put call.respond(HttpStatusCode.BadRequest)
			val count = keys.addOneTimePrekeys(principal.userId, request.oneTimePrekeys)
				?: return@put call.respond(HttpStatusCode.Conflict)
			call.respond(HttpStatusCode.OK, PrekeyCountResponse(count))
		}
	}
}