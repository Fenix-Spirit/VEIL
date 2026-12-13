import com.spiritfenix.veil.server.auth.Argon2PasswordHasher
import com.spiritfenix.veil.server.auth.PasswordHasher

val testHasher = Argon2PasswordHasher(memoryKiB = 64, iterations = 1, parallelism = 1)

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