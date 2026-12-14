package com.spiritfenix.veil.server.plugins

import com.spiritfenix.veil.server.auth.SessionPrincipal
import com.spiritfenix.veil.server.auth.SessionRepository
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
				val hash = tokenHash(credential.token)
				val session = sessions.findByAccessHash(hash)
				if (session != null && session.isAccessValid(Instant.now(clock))) {
					SessionPrincipal(session.userId, session.id, session.deviceId)
				}
				else{
					null
				}
			}
		}
	}
}