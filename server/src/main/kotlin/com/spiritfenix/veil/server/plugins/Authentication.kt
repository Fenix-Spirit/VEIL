package com.spiritfenix.veil.server.plugins

import com.spiritfenix.veil.server.auth.SessionRepository
import com.spiritfenix.veil.server.auth.principalForToken
import io.ktor.server.application.*
import io.ktor.server.auth.*
import java.time.Clock

fun Application.configureAuthentication(sessions: SessionRepository, clock: Clock) {
	install(Authentication) {
		bearer("session") {
			authenticate { credential ->
				principalForToken(sessions, clock, credential.token)
			}
		}
	}
}