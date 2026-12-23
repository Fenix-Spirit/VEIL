package auth

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import testModule
import kotlin.test.Test
import kotlin.test.assertEquals

class HealthTest {
	@Test
	fun healthEndpointReturnsOK() = testApplication {
		application { testModule() }

		val response = client.get("/health")
		assertEquals(HttpStatusCode.OK, response.status)
		assertEquals("OK", response.bodyAsText())
	}

	@Test
	fun wrongRouteReturnsNotFound() = testApplication {
		application { testModule() }

		val response = client.get("/wrong")
		assertEquals(HttpStatusCode.NotFound, response.status)
	}
}