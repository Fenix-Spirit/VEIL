package auth

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import io.ktor.client.call.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import testModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RegisterTest {
	@Test
	fun registerEndpointWorks() = testApplication {
		application { testModule() }
		client = createClient {
			install(ContentNegotiation) { json(ProtocolJson) }
		}

		val response = client.post("/v1/auth/register") {
			setBody(
				RegisterRequest(
					username = "user123",
					password = "PasSwD0192",
					keyBundle = KeyBundle(
						"qzwxecrvt", "qwertyuiop", "asdfghjkl", SignedPrekey(12345, "prekey", "zxcvbnm"),
						listOf(
							OneTimePrekey(123, "123"),
							OneTimePrekey(234, "234"),
							OneTimePrekey(345, "345"),
							OneTimePrekey(456, "456")
						), 1
					),
					termsVersion = 1,
					ageConfirmed = true
				)
			)
			contentType(ContentType.Application.Json)
		}
		assertEquals(HttpStatusCode.Created, response.status)
		(val accessToken, val refreshToken) = response.body<AuthResponse>()
		assertTrue(accessToken.isNotEmpty())
		assertTrue(refreshToken.isNotEmpty())
	}

	@Test
	fun aPasswordNeedsEightCharacters() = testApplication {
		application { testModule() }
		client = createClient {
			install(ContentNegotiation) { json(ProtocolJson) }
		}

		suspend fun register(password: String) = client.post("/v1/auth/register") {
			contentType(ContentType.Application.Json)
			setBody(
				RegisterRequest(
					username = "user123",
					password = password,
					keyBundle = KeyBundle(
						"qzwxecrvt", "qwertyuiop", "asdfghjkl", SignedPrekey(12345, "prekey", "zxcvbnm"),
						listOf(OneTimePrekey(123, "123")), 1
					),
					termsVersion = 1,
					ageConfirmed = true
				)
			)
		}.status

		assertEquals(HttpStatusCode.BadRequest, register("1234567"))
		// the same name is still free, so the refused attempt created nothing
		assertEquals(HttpStatusCode.Created, register("12345678"))
	}

	@Test
	fun nonJsonBodyFails() = testApplication {
		application { testModule() }
		client = createClient {
			install(ContentNegotiation) { json(ProtocolJson) }
		}

		val response = client.post("/v1/auth/register") {
			setBody("not json at all")
			contentType(ContentType.Application.Json)
		}
		assertEquals(HttpStatusCode.BadRequest, response.status)
		assertEquals("", response.bodyAsText())
	}

	@Test
	fun missingRequiredFieldRejected() = testApplication {
		application { testModule() }
		client = createClient {
			install(ContentNegotiation) { json(ProtocolJson) }
		}

		val response = client.post("/v1/auth/register") {
			setBody("""{"username":"alice","password":"pw","termsVersion":1,"ageConfirmed":true}""")
			contentType(ContentType.Application.Json)
		}
		assertEquals(HttpStatusCode.BadRequest, response.status)
		assertEquals("", response.bodyAsText())
	}

	@Test
	fun noLeakTest() = testApplication {
		application { testModule() }
		client = createClient {
			install(ContentNegotiation) { json(ProtocolJson) }
		}

		val logger = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as ch.qos.logback.classic.Logger
		val listAppender = ListAppender<ILoggingEvent>()
		listAppender.start()
		logger.addAppender(listAppender)
		try {
			val response = client.post("/v1/auth/register") {
				setBody("""{"username":"alice","password":PW-secret-123,"termsVersion":1}""")
				contentType(ContentType.Application.Json)
			}
			assertEquals(HttpStatusCode.BadRequest, response.status)
		} finally {
			logger.detachAppender(listAppender)
			listAppender.stop()
			assertTrue(listAppender.list.isNotEmpty())
			val secret = "PW-secret-123"
			for (event in listAppender.list) {
				val text = event.formattedMessage + (event.throwableProxy?.let { ThrowableProxyUtil.asString(it) } ?: "")
				assertFalse(secret in text, "secret leaked in log: $text")
			}
		}
	}
}