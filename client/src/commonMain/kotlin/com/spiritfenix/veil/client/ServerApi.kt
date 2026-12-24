package com.spiritfenix.veil.client

import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode.Companion.Conflict
import io.ktor.http.HttpStatusCode.Companion.Created
import io.ktor.http.contentType
import io.ktor.utils.io.CancellationException

internal sealed interface RegisterResult {
	data class Registered(val session: AuthResponse) : RegisterResult
	data object UsernameTaken : RegisterResult
}
internal class RequestFailed(val status: Int? = null) : Exception("Request failed (status $status)")

internal class ServerApi(private val client: HttpClient) {
	suspend fun register(request: RegisterRequest): RegisterResult {
		try {
			val response = client.post("/v1/auth/register") {
				contentType(ContentType.Application.Json)
				setBody(request)
			}

			return when (response.status) {
				Created -> RegisterResult.Registered(response.body())
				Conflict -> RegisterResult.UsernameTaken
				else -> throw RequestFailed(response.status.value)
			}
		} catch (e: CancellationException) {
			throw e
		} catch (e: RequestFailed) {
			throw e
		} catch (e: Throwable) {
			throw RequestFailed()
		}
	}
}