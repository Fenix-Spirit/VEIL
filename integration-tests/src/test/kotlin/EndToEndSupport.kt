import com.spiritfenix.veil.client.MessageContent
import com.spiritfenix.veil.client.ReceivedMessage
import com.spiritfenix.veil.client.Registration
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.server.auth.Argon2PasswordHasher
import com.spiritfenix.veil.server.auth.AuthConfig
import com.spiritfenix.veil.server.auth.CURRENT_TERMS_VERSION
import com.spiritfenix.veil.server.auth.UserRepository
import com.spiritfenix.veil.server.module
import com.spiritfenix.veil.server.relay.ConnectionRegistry
import com.spiritfenix.veil.server.relay.EnqueueResult
import com.spiritfenix.veil.server.relay.MessageQueue
import com.spiritfenix.veil.server.relay.QueuedMessage
import com.spiritfenix.veil.server.storesFor
import com.spiritfenix.veil.storage.vault.BlobStorage
import com.spiritfenix.veil.storage.vault.PassphraseKeyVault
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.time.Clock
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.seconds

/** Every user in these tests has the same password. */
const val PASSWORD = "a long password"

/** The disk of one device. Every client has its own, as two laptops would. */
class MemoryDisk : BlobStorage {
	private val files = mutableMapOf<String, ByteArray>()
	override suspend fun read(name: String): ByteArray? = files[name]?.copyOf()
	override suspend fun write(name: String, data: ByteArray) { files[name] = data.copyOf() }
	override suspend fun delete(name: String) { files.remove(name) }
}

/** The server's real queue, which also remembers everything it was ever asked to store. */
class RecordingQueue(private val real: MessageQueue) : MessageQueue by real {
	val everStored = CopyOnWriteArrayList<QueuedMessage>()

	override suspend fun enqueue(message: QueuedMessage): EnqueueResult {
		everStored.add(message)
		return real.enqueue(message)
	}
}

/** A running server, and what the tests need to look inside it. */
class TestServer(
	private val url: String,
	private val engine: HttpClientEngine,
	private val users: UserRepository,
	val queue: RecordingQueue,
) {
	/** Opens the app on this disk. Doing it again with the same disk is a restart. */
	suspend fun startApp(disk: MemoryDisk): VeilClient {
		// few iterations, to keep the tests fast
		val vault = PassphraseKeyVault.open(disk, "correct horse", iterations = 1_000)
		return VeilClient(url, engine, vault)
	}

	/** A new account on this disk. Its handle is `<username>@server`. */
	suspend fun newUser(username: String, disk: MemoryDisk = MemoryDisk()): VeilClient {
		val client = startApp(disk)
		val registration = client.register(username, PASSWORD, CURRENT_TERMS_VERSION, ageConfirmed = true)
		assertEquals(Registration.Created("$username@server"), registration)
		return client
	}

	/** How many messages the server is holding for this user. */
	suspend fun waitingFor(username: String): Int {
		val user = assertNotNull(users.findUser(username), "$username has no account")
		return queue.pending(user.uuid).size
	}
}

/**
 * Starts a real server on a free port and runs the test against it.
 *
 * It uses `runBlocking` and not `runTest`, because the network needs real time.
 */
fun endToEnd(test: suspend CoroutineScope.(TestServer) -> Unit): Unit = runBlocking {
	val hasher = Argon2PasswordHasher(memoryKiB = 64, iterations = 1, parallelism = 1)
	val dummyHash = hasher.hash("dummy-password")
	val stores = storesFor("memory")
	val recordingQueue = RecordingQueue(stores.queue)

	val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
		module(
			users = stores.users,
			sessions = stores.sessions,
			keys = stores.keys,
			hasher = hasher,
			config = AuthConfig(Duration.ofMinutes(15), Duration.ofDays(30)),
			clock = Clock.systemUTC(),
			dummyHash = dummyHash,
			registry = ConnectionRegistry(),
			queue = recordingQueue,
			accounts = stores.accounts,
		)
	}
	val engine = CIO.create()
	try {
		server.start(wait = false)
		// port 0 means "any free port", so the real number is only known now
		val port = server.engine.resolvedConnectors().first().port
		val testServer = TestServer("http://127.0.0.1:$port", engine, stores.users, recordingQueue)
		withTimeout(30.seconds) {
			test(testServer)
			// closes the connections opened by goOnline, which would run forever
			coroutineContext.cancelChildren()
		}
	} finally {
		engine.close()
		server.stop(100, 1_000)
	}
}

/** Connects in the background. Everything the user receives goes to the returned channel. */
fun CoroutineScope.goOnline(client: VeilClient): Channel<ReceivedMessage> {
	val inbox = Channel<ReceivedMessage>(Channel.UNLIMITED)
	launch { client.connect { message -> inbox.send(message) } }
	return inbox
}

/** Waits for the next message, which must be readable. */
suspend fun Channel<ReceivedMessage>.nextText(): String =
	assertIs<MessageContent.Text>(receive().content).text
