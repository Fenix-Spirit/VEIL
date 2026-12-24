package com.spiritfenix.veil.client

import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.Conflict
import io.ktor.http.HttpStatusCode.Companion.Created
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.appendPathSegments
import io.ktor.http.contentType
import io.ktor.utils.io.CancellationException

internal sealed interface RegisterResult {
	data class Registered(val session: AuthResponse) : RegisterResult
	data object UsernameTaken : RegisterResult
}
internal class RequestFailed(val status: Int? = null) : Exception("Request failed (status $status)")

internal class ServerApi(private val client: HttpClient) {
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
}