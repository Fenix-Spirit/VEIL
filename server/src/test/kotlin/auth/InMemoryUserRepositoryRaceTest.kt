package auth

import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class InMemoryUserRepositoryRaceTest {
	@Test
	fun onlyOneOfManyParallelCreatesWins() = runBlocking {
		repeat(200) { round ->
			val repository = InMemoryUserRepository()
			val startGun = CompletableDeferred<Unit>()

			val attempts = (1..200).map { i ->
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