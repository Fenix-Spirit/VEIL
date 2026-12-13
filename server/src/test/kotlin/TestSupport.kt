import com.spiritfenix.veil.server.auth.*
import com.spiritfenix.veil.server.module
import io.ktor.server.application.Application
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Duration

val testHasher = Argon2PasswordHasher(memoryKiB = 64, iterations = 1, parallelism = 1)
val testConfig = AuthConfig(accessTtl = Duration.ofMinutes(15), refreshTtl = Duration.ofDays(30))
val testDummyHash: String = runBlocking { testHasher.hash("dummy-password") }

class CountingHasher(private val delegate: PasswordHasher = testHasher) : PasswordHasher {
	val hashes = java.util.concurrent.atomic.AtomicInteger()
	val verifies = java.util.concurrent.atomic.AtomicInteger()
	val storedValues = java.util.concurrent.CopyOnWriteArrayList<String>()

	override suspend fun hash(password: String): String {
		hashes.incrementAndGet()
		return delegate.hash(password)
	}

	override suspend fun verify(password: String, stored: String): Boolean {
		verifies.incrementAndGet()
		storedValues.add(stored)
		return delegate.verify(password, stored)
	}
}

fun Application.testModule(
	users: UserRepository = InMemoryUserRepository(),
	sessions: SessionRepository = InMemorySessionRepository(),
	hasher: PasswordHasher = testHasher,
	config: AuthConfig = testConfig,
	clock: Clock = Clock.systemUTC(),
) = module(users, sessions, hasher, config, clock, testDummyHash)