package auth

import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class InMemoryUserRepositoryTest {
	@Test
	fun createNewUser() = runTest {
		val repository = InMemoryUserRepository()
		val user = repository.createUser("test", "HASH-12345")
		assertEquals("test", user?.username)
		assertEquals("HASH-12345", user?.passwordHash)
	}

	@Test
	fun multipleUsersSameNameFails() = runTest {
		val repository = InMemoryUserRepository()
		repository.createUser("test", "HASH-12345")
		val user2 = repository.createUser("test", "HASH-67890")
		val user1 = repository.findUser("test")
		assertEquals(null, user2)
		assertEquals("HASH-12345", user1?.passwordHash)
	}

	@Test
	fun findUserTest() = runTest {
		val repository = InMemoryUserRepository()
		val user = repository.createUser("test", "HASH-12345")
		val foundUser = repository.findUser("test")
		val noUser = repository.findUser("nope")
		assertEquals(user, foundUser)
		assertEquals(null, noUser)

	}
}