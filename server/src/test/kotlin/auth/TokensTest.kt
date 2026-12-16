package auth

import com.spiritfenix.veil.server.auth.newToken
import com.spiritfenix.veil.server.auth.tokenHash
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TokensTest {
	@Test
	fun tokenIs43UrlSafeCharacters() {
		repeat(100) {
			assertTrue(Regex("[A-Za-z0-9_-]{43}").matches(newToken()))
		}
	}

	@Test
	fun tokensDoNotRepeat() {
		val tokens = (1..10_000).map { newToken() }
		assertEquals(10_000, tokens.toSet().size)
	}

	@Test
	fun hashMatchesTheSha256KnownAnswer() {
		// SHA-256("abc"), from the NIST test vectors, in lowercase hex.
		assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", tokenHash("abc"))
	}

	@Test
	fun hashIsDeterministicAndDependsOnTheInput() {
		assertEquals(tokenHash("one"), tokenHash("one"))
		assertNotEquals(tokenHash("one"), tokenHash("two"))
	}

	@Test
	fun hashDoesNotContainTheToken() {
		val token = newToken()
		assertFalse(token in tokenHash(token))
	}
}