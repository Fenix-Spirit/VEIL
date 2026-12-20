package auth

import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.Uuid

class InMemoryUserRepositoryFindByIdTest {
	@Test
	fun aCreatedUserIsFoundByItsId() = runTest {
		val repository = InMemoryUserRepository()
		val alice = repository.createUser("alice", "HASH-A")!!
		val bob = repository.createUser("bob", "HASH-B")!!

		assertEquals(alice, repository.findById(alice.uuid))
		assertEquals(bob, repository.findById(bob.uuid))
	}

	@Test
	fun anUnknownIdFindsNothing() = runTest {
		val repository = InMemoryUserRepository()
		repository.createUser("alice", "HASH-A")

		assertNull(repository.findById(Uuid.random()))
	}

	@Test
	fun findingByIdAndByNameAgree() = runTest {
		val repository = InMemoryUserRepository()
		val alice = repository.createUser("alice", "HASH-A")!!

		assertEquals(repository.findUser("alice"), repository.findById(alice.uuid))
	}

	@Test
	fun aFailedCreateDoesNotChangeWhatTheIdFinds() = runTest {
		val repository = InMemoryUserRepository()
		val alice = repository.createUser("alice", "HASH-A")!!

		assertNull(repository.createUser("alice", "HASH-OTHER"))

		assertEquals("HASH-A", repository.findById(alice.uuid)?.passwordHash)
	}
}
