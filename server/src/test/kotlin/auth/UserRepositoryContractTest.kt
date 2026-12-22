package auth

import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.PostgresUserRepository
import com.spiritfenix.veil.server.auth.UserRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import migratedDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.uuid.Uuid

/**
 * The rules every UserRepository must follow, whatever it stores users in.
 * The subclasses below only say HOW to create one; they inherit all of these tests.
 */
abstract class UserRepositoryContract {
	abstract fun newRepository(): UserRepository

	@Test
	fun createReturnsTheNewUser() = runTest {
		val user = assertNotNull(newRepository().createUser("alice", "HASH-A"))
		assertEquals("alice", user.username)
		assertEquals("HASH-A", user.passwordHash)
	}

	@Test
	fun aCreatedUserIsFoundByNameAndById() = runTest {
		val repository = newRepository()
		val alice = assertNotNull(repository.createUser("alice", "HASH-A"))
		val bob = assertNotNull(repository.createUser("bob", "HASH-B"))

		assertEquals(alice, repository.findUser("alice"))
		assertEquals(alice, repository.findById(alice.uuid))
		assertEquals(bob, repository.findUser("bob"))
		assertEquals(bob, repository.findById(bob.uuid))
	}

	@Test
	fun unknownUsersAreNotFound() = runTest {
		val repository = newRepository()
		repository.createUser("alice", "HASH-A")
		assertNull(repository.findUser("nope"))
		assertNull(repository.findById(Uuid.random()))
	}

	@Test
	fun aTakenNameReturnsNullAndChangesNothing() = runTest {
		val repository = newRepository()
		val alice = assertNotNull(repository.createUser("alice", "HASH-A"))

		assertNull(repository.createUser("alice", "HASH-OTHER"))

		assertEquals(alice, repository.findUser("alice"))
		assertEquals(alice, repository.findById(alice.uuid))
	}

	@Test
	fun ofManyParallelCreatesExactlyOneWins() = runBlocking<Unit> {
		repeat(5) { round ->
			val repository = newRepository()
			val startGun = CompletableDeferred<Unit>()
			val attempts = (1..50).map { i ->
				async(Dispatchers.Default) {
					startGun.await()
					repository.createUser("race", "HASH-$i")
				}
			}
			startGun.complete(Unit)

			val winners = attempts.awaitAll().filterNotNull()
			assertEquals(1, winners.size, "round $round: expected exactly one winner")
			assertEquals(winners.single(), repository.findUser("race"), "round $round: stored user is not the winner")
		}
	}
}

class InMemoryUserRepositoryContractTest : UserRepositoryContract() {
	override fun newRepository() = InMemoryUserRepository()
}

class PostgresUserRepositoryTest : UserRepositoryContract() {
	override fun newRepository() = PostgresUserRepository(migratedDatabase().exposed())

	@Test
	fun usersSurviveARestart() = runTest {
		val db = migratedDatabase()
		val alice = assertNotNull(PostgresUserRepository(db.exposed()).createUser("alice", "HASH-A"))

		// a new repository object on the same database: what a server restart looks like
		assertEquals(alice, PostgresUserRepository(db.exposed()).findUser("alice"))
	}
}
