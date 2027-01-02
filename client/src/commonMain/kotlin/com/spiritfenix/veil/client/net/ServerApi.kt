package com.spiritfenix.veil.client.net

import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RefreshRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.PrekeyCountResponse
import com.spiritfenix.veil.protocol.restdtos.keys.ReplenishPrekeysRequest
import io.ktor.client.call.*
import io.ktor.client.engine.*
import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.http.HttpStatusCode.Companion.Conflict
import io.ktor.http.HttpStatusCode.Companion.Created
import io.ktor.http.HttpStatusCode.Companion.NoContent
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.utils.io.*
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

internal sealed interface RegisterResult {
	data class Registered(val session: AuthResponse) : RegisterResult
	data object UsernameTaken : RegisterResult
}
open class RequestFailed(val status: Int? = null) : Exception("Request failed (status $status)")
internal class ConnectionLost : RequestFailed()
internal sealed interface LoginResult {
	data class LoggedIn(val session: AuthResponse) : LoginResult
	data object WrongCredentials : LoginResult
}
internal sealed interface RefreshResult {
	data class Refreshed(val session: AuthResponse) : RefreshResult
	data object Refused : RefreshResult
}

internal class ServerApi(private val serverUrl: String, engine: HttpClientEngine) {
	private val client = veilHttpClient(serverUrl, engine)
	private suspend fun <T> request(block: suspend () -> T): T {
		try {
			return block()
		} catch (e: CancellationException) {
			throw e
		} catch (e: RequestFailed) {
			throw e
		} catch (e: Throwable) {
			throw RequestFailed()
		}
	}

	suspend fun register(content: RegisterRequest): RegisterResult = request {
		val response = client.post("/v1/auth/register") {
			contentType(ContentType.Application.Json)
			setBody(content)
		}
		when (response.status) {
			Created -> RegisterResult.Registered(response.body())
			Conflict -> RegisterResult.UsernameTaken
			else -> throw RequestFailed(response.status.value)
		}
	}

	suspend fun fetchKeyBundle(accessToken: String, handle: String): FetchedKeyBundle? = request {
		val response = client.get("/v1/keys") {
			url { appendPathSegments(handle, encodeSlash = true) }
			bearerAuth(accessToken)
		}
		when (response.status) {
			OK -> response.body()
			NotFound -> null
			else -> throw RequestFailed(response.status.value)
		}
	}

	suspend fun openRelay(accessToken: String): RelayConnection = request {
		withTimeoutOrNull(10.seconds) {
			val session = client.webSocketSession(serverUrl.replaceFirst("http", "ws")) {
				url { appendPathSegments("ws") }
			}
			try {
				val relayCon = RelayConnection(session)
				relayCon.authenticate(accessToken)
				return@withTimeoutOrNull relayCon
			} catch (e: Throwable) {
				session.cancel()
				throw e
			}
		} ?: throw RequestFailed()

	}

	suspend fun login(content: LoginRequest): LoginResult = request {
		val response = client.post("/v1/auth/login") {
			contentType(ContentType.Application.Json)
			setBody(content)
		}
		when (response.status) {
			OK -> LoginResult.LoggedIn(response.body())
			Unauthorized -> LoginResult.WrongCredentials

			else -> throw RequestFailed(response.status.value)
		}
	}

	suspend fun refresh(refreshToken: String): RefreshResult = request {
		val response = client.post("/v1/auth/refresh") {
			contentType(ContentType.Application.Json)
			setBody(RefreshRequest(refreshToken))
		}
		when (response.status) {
			OK -> RefreshResult.Refreshed(response.body())
			Unauthorized -> RefreshResult.Refused
			else -> throw RequestFailed(response.status.value)
		}
	}

	suspend fun prekeyCount(accessToken: String): Int = request {
		val response = client.get("/v1/keys/prekeys") {
			bearerAuth(accessToken)
		}
		when (response.status) {
			OK -> response.body<PrekeyCountResponse>().remaining
			else -> throw RequestFailed(response.status.value)
		}
	}

	suspend fun uploadPrekeys(accessToken: String, prekeys: List<OneTimePrekey>): Int = request {
		val response = client.put("/v1/keys/prekeys") {
			bearerAuth(accessToken)
			contentType(ContentType.Application.Json)
			setBody(ReplenishPrekeysRequest(prekeys))
		}
		when (response.status) {
			OK -> response.body<PrekeyCountResponse>().remaining
			else -> throw RequestFailed(response.status.value)
		}
	}

	suspend fun logout(accessToken: String) = request {
		val response = client.post("/v1/auth/logout") {
			bearerAuth(accessToken)
		}
		if (response.status != NoContent)
			throw RequestFailed(response.status.value)
	}
}