package com.spiritfenix.veil.server

import com.spiritfenix.veil.server.auth.*
import com.spiritfenix.veil.server.auth.authRoutes
import com.spiritfenix.veil.server.auth.newToken
import com.spiritfenix.veil.server.auth.productionPasswordHasher
import com.spiritfenix.veil.server.health.healthRoutes
import com.spiritfenix.veil.server.keys.KeyDirectory
import com.spiritfenix.veil.server.keys.keysRoutes
import com.spiritfenix.veil.server.plugins.*
import com.spiritfenix.veil.server.relay.ConnectionRegistry
import com.spiritfenix.veil.server.relay.MessageQueue
import com.spiritfenix.veil.server.relay.QUEUE_RETENTION
import com.spiritfenix.veil.server.relay.purgeExpiredMessages
import com.spiritfenix.veil.server.relay.relayRoutes
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.routing.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration as KotlinDuration
import kotlin.time.Duration.Companion.seconds

fun main() {
	val rawPort = System.getenv("PORT")
	val port = if (rawPort == null) 8080 else {
		val parsed = rawPort.toIntOrNull()
		require(parsed != null && parsed in 0..65535) { "Invalid port value: $rawPort" }
		parsed
	}
	embeddedServer(
		Netty,
		port = port
	) {
		val hasher = productionPasswordHasher()
		val dummyHash = runBlocking { hasher.hash(newToken()) }
		val config = AuthConfig(Duration.ofMinutes(30), Duration.ofDays(30))
		val store = System.getenv("STORE")
		if (store == "memory") {
			LoggerFactory.getLogger("main").warn("Using memory implementations, data will be lost on restart")
		}
		val stores = storesFor(store)
		module(
			users = stores.users,
			sessions = stores.sessions,
			keys = stores.keys,
			hasher = hasher,
			config = config,
			clock = Clock.systemUTC(),
			dummyHash = dummyHash,
			registry = ConnectionRegistry(),
			queue = stores.queue,
			accounts = stores.accounts
		)
		monitor.subscribe(ApplicationStopped) { stores.close() }
	}.start(wait = true)
}
private suspend fun runCleanup(logger: Logger, name: String, cleanup: suspend () -> Int) {
	try {
		val count = cleanup()
		if (count > 0) logger.info("Deleted {} {}", count, name)
	} catch (e: Exception) {
		if (e is CancellationException) {
			currentCoroutineContext().ensureActive()
		}
		logger.error("Failed to purge {}: {}", name, e::class.simpleName)
	}
}

fun Application.module(
	users: UserRepository,
	sessions: SessionRepository,
	keys: KeyDirectory,
	hasher: PasswordHasher,
	config: AuthConfig,
	clock: Clock,
	dummyHash: String,
	registry: ConnectionRegistry,
	queue: MessageQueue,
	accounts: AccountRegistration,
	authTimeout: KotlinDuration = 10.seconds
) {
	configureSerialization()
	configureErrorHandling()
	configureAuthentication(sessions, clock)
	configureWebSockets()
	val authenticator = Authenticator(users, hasher, dummyHash)
	val issuer = SessionIssuer(sessions, config, clock)

	routing {
		healthRoutes()
		authRoutes(users,hasher,authenticator,issuer,sessions,clock,accounts)
		keysRoutes(keys,users)
		relayRoutes(sessions, clock, registry, users, queue, authTimeout)
	}
	launch {
		val logger = environment.log
		while (isActive) {
			runCleanup(logger, "expired messages") {
				purgeExpiredMessages(queue, registry, clock.instant(), QUEUE_RETENTION)
			}
			runCleanup(logger, "expired sessions") {
				sessions.deleteExpired(clock.instant())
			}
			delay(1.hours)
		}
	}
}