import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.module
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class HealthTest {
	@Test
	fun healthEndpointReturnsOK() = testApplication {
		application {
			module(InMemoryUserRepository(),testHasher)
		}

		val response = client.get("/health")
		assertEquals(HttpStatusCode.OK, response.status)
		assertEquals("OK", response.bodyAsText())
	}

	@Test
	fun wrongRouteReturnsNotFound() = testApplication {
		application {
			module(InMemoryUserRepository(),testHasher)
		}

		val response = client.get("/wrong")
		assertEquals(HttpStatusCode.NotFound, response.status)
	}
}