package auth

import CountingHasher
import com.spiritfenix.veil.server.auth.Authenticator
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.User
import kotlinx.coroutines.test.runTest
import testHasher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AuthenticatorTest {
	private class Fixture(val hasher: CountingHasher, val authenticator: Authenticator, val alice: User, val dummy: String)

	private suspend fun fixture(): Fixture {
		val users = InMemoryUserRepository()
		val hasher = CountingHasher()
		val alice = users.createUser("alice", testHasher.hash("correct horse"))!!
		val dummy = testHasher.hash("dummy-password")
		return Fixture(hasher, Authenticator(users, hasher, dummy), alice, dummy)
	}

	@Test
	fun correctCredentialsReturnTheUser() = runTest {
		val f = fixture()
		assertEquals(f.alice, f.authenticator.authenticate("alice", "correct horse"))
	}

	@Test
	fun theUsernameIsNormalisedBeforeTheLookup() = runTest {
		val f = fixture()
		assertEquals(f.alice, f.authenticator.authenticate("ALICE", "correct horse"))
	}

	@Test
	fun wrongPasswordReturnsNull() = runTest {
		val f = fixture()
		assertNull(f.authenticator.authenticate("alice", "wrong horse"))
	}

	@Test
	fun unknownUserReturnsNull() = runTest {
		val f = fixture()
		assertNull(f.authenticator.authenticate("nobody", "correct horse"))
	}

	@Test
	fun malformedUsernameReturnsNull() = runTest {
		val f = fixture()
		assertNull(f.authenticator.authenticate("a@b", "correct horse"))
	}

	@Test
	fun everyValidLookingAttemptCostsExactlyOneVerify() = runTest {
		val f = fixture()
		f.authenticator.authenticate("alice", "correct horse")
		f.authenticator.authenticate("alice", "wrong horse")
		f.authenticator.authenticate("nobody", "correct horse")
		assertEquals(3, f.hasher.verifies.get())
	}

	@Test
	fun unknownUserIsVerifiedAgainstTheDummyHash() = runTest {
		val f = fixture()
		f.authenticator.authenticate("nobody", "correct horse")
		assertEquals(listOf(f.dummy), f.hasher.storedValues.toList())
	}

	@Test
	fun malformedUsernameCostsNoVerify() = runTest {
		val f = fixture()
		f.authenticator.authenticate("a@b", "correct horse")
		assertEquals(0, f.hasher.verifies.get())
	}
}