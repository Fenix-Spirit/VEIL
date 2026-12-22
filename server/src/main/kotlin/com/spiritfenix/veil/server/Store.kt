package com.spiritfenix.veil.server

import com.spiritfenix.veil.server.auth.*
import com.spiritfenix.veil.server.db.DatabaseConfig
import com.spiritfenix.veil.server.db.PostgresDatabase
import com.spiritfenix.veil.server.keys.*
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import com.spiritfenix.veil.server.relay.MessageQueue
import com.spiritfenix.veil.server.relay.PostgresMessageQueue

class Stores(
	val users: UserRepository,
	val sessions: SessionRepository,
	val keys: KeyDirectory,
	val queue: MessageQueue,
	private val onClose: () -> Unit = {},
) : AutoCloseable {
	override fun close() {
		onClose()
	}
}
fun storesFor(store: String?, env: (String) -> String? = System::getenv): Stores {
	return when (store) {
		"memory" -> Stores(
			InMemoryUserRepository(),
			InMemorySessionRepository(),
			InMemoryKeyDirectory(),
			InMemoryMessageQueue(),
		)
		"postgres" -> {
			val db = PostgresDatabase(
				DatabaseConfig(
					env("POSTGRES_URL") ?: throw IllegalArgumentException("POSTGRES_URL must be set"),
					env("POSTGRES_USER") ?: throw IllegalArgumentException("POSTGRES_USER must be set"),
					env("POSTGRES_PASSWORD") ?: throw IllegalArgumentException("POSTGRES_PASSWORD must be set")
				)
			)
			Stores(
				PostgresUserRepository(db.database),
				PostgresSessionRepository(db.database),
				PostgresKeyDirectory(db.database),
				PostgresMessageQueue(db.database)
			) { db.close() }
		}
		else -> throw IllegalArgumentException("STORE must be 'memory' or 'postgres' (got '$store')")
	}
}