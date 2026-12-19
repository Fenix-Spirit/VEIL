package com.spiritfenix.veil.server.plugins

import com.spiritfenix.veil.server.auth.SessionRepository
import com.spiritfenix.veil.server.auth.principalForToken
import com.spiritfenix.veil.server.auth.tokenHash
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import java.time.Clock
import java.time.Instant

fun Application.configureAuthentication(sessions: SessionRepository, clock: Clock) {
	install(Authentication) {
		bearer("session") {
			authenticate { credential ->
				principalForToken(sessions, clock, credential.token)
			}
		}
	}
}