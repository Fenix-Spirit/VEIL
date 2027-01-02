package com.spiritfenix.veil.client.auth

import com.spiritfenix.veil.client.net.RefreshResult
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.net.ServerApi
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal class SessionKeeper(private val api: ServerApi, private val store: SessionStore, private val answerTimeout: Duration = 10.seconds) {
	private val mutex = Mutex()
	private var current: String? = null
	private val _changes = MutableStateFlow(0)
	val changes = _changes.asStateFlow()

	private suspend fun keep(session: AuthResponse) {
		store.save(session.refreshToken)
		_changes.update { it + 1 }
		current = session.accessToken
	}
	private suspend fun refresh(): String {
		val refreshToken = store.load() ?: throw RequestFailed(401)
		val response = withTimeoutOrNull(answerTimeout) { api.refresh(refreshToken) } ?: throw RequestFailed()
		when (response) {
			is RefreshResult.Refreshed -> {
				keep(response.session)
				return response.session.accessToken
			}
			is RefreshResult.Refused -> {
				store.delete()
				_changes.update { it + 1 }
				current = null
				throw RequestFailed(401)
			}
		}
	}


	suspend fun start(session: AuthResponse) = mutex.withLock {
		keep(session)
	}

	suspend fun accessToken(rejected: String? = null): String = mutex.withLock {
		current?.let { if (it != rejected) return it }
		withContext(NonCancellable) { refresh() }
	}

	suspend fun <T> withToken(request: suspend (String) -> T): T {
		val token = accessToken()
		try {
			return request(token)
		} catch (e: RequestFailed) {
			if (e.status != 401) {
				throw e
			}
		}
		val newToken = accessToken(token)
		return request(newToken)
	}

	suspend fun isLoggedIn(): Boolean {
		return store.load() != null
	}
	suspend fun end() = mutex.withLock{
		store.delete()
		_changes.update { it + 1 }
		current = null
	}
}