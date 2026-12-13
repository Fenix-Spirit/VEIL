import com.spiritfenix.veil.server.auth.Argon2PasswordHasher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class Argon2PasswordHasherTest {
	// Tiny parameters, for speed in tests only.
	private val hasher = Argon2PasswordHasher(memoryKiB = 64, iterations = 1, parallelism = 1)

	@Test
	fun correctPasswordVerifies() = runTest {
		val stored = hasher.hash("correct horse")
		assertTrue(hasher.verify("correct horse", stored))
	}

	@Test
	fun wrongPasswordDoesNotVerify() = runTest {
		val stored = hasher.hash("correct horse")
		assertFalse(hasher.verify("wrong horse", stored))
	}

	@Test
	fun sameInputGivesDifferentHashesBecauseOfTheSalt() = runTest {
		assertNotEquals(hasher.hash("pw"), hasher.hash("pw"))
	}

	@Test
	fun storedFormIsSelfDescribingAndDoesNotContainThePassword() = runTest {
		val stored = hasher.hash("PW-secret-123")
		assertTrue(stored.startsWith("\$argon2id\$v=19\$m=64,t=1,p=1\$"), stored)
		assertFalse("PW-secret-123" in stored)
	}

	@Test
	fun parametersAreReadFromTheStoredHashNotFromTheHasher() = runTest {
		val old = Argon2PasswordHasher(memoryKiB = 64, iterations = 1, parallelism = 1)
		val newer = Argon2PasswordHasher(memoryKiB = 128, iterations = 2, parallelism = 1)
		val stored = old.hash("pw")
		assertTrue(newer.verify("pw", stored))
		assertFalse(newer.verify("other", stored))
	}

	@Test
	fun unicodePasswordsWork() = runTest {
		val stored = hasher.hash("pässwörd-✓")
		assertTrue(hasher.verify("pässwörd-✓", stored))
		assertFalse(hasher.verify("passwörd-✓", stored))
	}

	@Test
	fun malformedStoredValuesAreRejectedWithoutThrowing() = runTest {
		for (garbage in listOf("", "garbage", "\$argon2id\$", "\$argon2id\$v=19\$m=64,t=1,p=1\$@@@\$@@@", "\$bcrypt\$x\$y")) {
			assertEquals(false, hasher.verify("pw", garbage), "stored: $garbage")
		}
	}
	@Test
	fun absurdStoredParametersAreRejectedBeforeAnyWork() = runTest {
		val salt = "A".repeat(22)
		val hash = "A".repeat(43)
		assertFalse(hasher.verify("pw", "\$argon2id\$v=19\$m=2000000,t=1,p=1\$$salt\$$hash"))
		assertFalse(hasher.verify("pw", "\$argon2id\$v=19\$m=64,t=2000000,p=1\$$salt\$$hash"))
		assertFalse(hasher.verify("pw", "\$argon2id\$v=19\$m=100000,t=1,p=1000\$$salt\$$hash"))
	}
	@Test
	fun hashFromTheReferenceImplementationVerifies() = runTest {
		// Generated with argon2-cffi (reference Argon2 C library): m=64, t=1, p=1.
		val stored = "\$argon2id\$v=19\$m=64,t=1,p=1\$mEYB3zpVw0F+FDr3OjHwog\$l4niYS19lk27RqpDztrdaX9JmHh9O6ZQiar/DbwX65Y"
		assertTrue(hasher.verify("correct horse battery staple", stored))
		assertFalse(hasher.verify("correct horse battery stapl", stored))
	}
}