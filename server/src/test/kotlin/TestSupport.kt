import com.spiritfenix.veil.server.auth.*
import com.spiritfenix.veil.server.keys.InMemoryKeyDirectory
import com.spiritfenix.veil.server.keys.KeyDirectory
import com.spiritfenix.veil.server.module
import com.spiritfenix.veil.server.relay.ConnectionRegistry
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import com.spiritfenix.veil.server.relay.MessageQueue
import io.ktor.server.application.Application
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Duration as KotlinDuration

val testHasher = Argon2PasswordHasher(memoryKiB = 64, iterations = 1, parallelism = 1)
val testConfig = AuthConfig(accessTtl = Duration.ofMinutes(15), refreshTtl = Duration.ofDays(30))
val testDummyHash: String = runBlocking { testHasher.hash("dummy-password") }

class CountingHasher(private val delegate: PasswordHasher = testHasher) : PasswordHasher {
	val hashes = AtomicInteger()
	val verifies = AtomicInteger()
	val storedValues = CopyOnWriteArrayList<String>()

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
	keys: KeyDirectory = InMemoryKeyDirectory(),
	accounts: AccountRegistration = InMemoryAccountRegistration(users, keys),
	registry: ConnectionRegistry = ConnectionRegistry(),
	queue: MessageQueue = InMemoryMessageQueue(),
	hasher: PasswordHasher = testHasher,
	config: AuthConfig = testConfig,
	clock: Clock = Clock.systemUTC(),
	authTimeout: KotlinDuration = 10.seconds,
) = module(
	users = users,
	sessions = sessions,
	keys = keys,
	accounts = accounts,
	registry = registry,
	queue = queue,
	hasher = hasher,
	config = config,
	clock = clock,
	dummyHash = testDummyHash,
	authTimeout = authTimeout,
)

class MutableClock(private var now: Instant) : Clock() {
	override fun getZone(): ZoneId = ZoneOffset.UTC
	override fun withZone(zone: ZoneId): Clock = this
	override fun instant(): Instant = now
	fun advance(duration: Duration) { now = now.plus(duration) }
}