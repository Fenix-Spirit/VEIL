package com.spiritfenix.veil.client

import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class SessionKeeper(private val api: ServerApi, private val store: SessionStore) {
	private val mutex = Mutex()
	private var current: String? = null

	private suspend fun keep(session: AuthResponse) {
		store.save(session.refreshToken)
		current = session.accessToken
	}

	suspend fun start(session: AuthResponse) = mutex.withLock {
		keep(session)
	}

	suspend fun accessToken(rejected: String? = null): String = mutex.withLock {
		current?.let { if (it != rejected) return it }
		val refreshToken = store.load() ?: throw RequestFailed(401)
		val response = api.refresh(refreshToken)
		when (response) {
			is RefreshResult.Refreshed -> {
				keep(response.session)
				return response.session.accessToken
			}
			is RefreshResult.Refused -> {
				store.delete()
				current = null
				throw RequestFailed(401)
			}
		}
	}
}