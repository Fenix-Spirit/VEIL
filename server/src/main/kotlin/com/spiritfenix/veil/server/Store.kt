package com.spiritfenix.veil.server

import com.spiritfenix.veil.server.auth.*
import com.spiritfenix.veil.server.db.DatabaseConfig
import com.spiritfenix.veil.server.db.PostgresDatabase
import com.spiritfenix.veil.server.keys.InMemoryKeyDirectory
import com.spiritfenix.veil.server.keys.KeyDirectory
import com.spiritfenix.veil.server.keys.PostgresKeyDirectory
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import com.spiritfenix.veil.server.relay.MessageQueue
import com.spiritfenix.veil.server.relay.PostgresMessageQueue

class Stores(
	val users: UserRepository,
	val sessions: SessionRepository,
	val keys: KeyDirectory,
	val queue: MessageQueue,
	val accounts: AccountRegistration,
	private val onClose: () -> Unit = {},
) : AutoCloseable {
	override fun close() {
		onClose()
	}
}
fun storesFor(store: String?, env: (String) -> String? = System::getenv): Stores {
	return when (store) {
		"memory" -> {
			val users = InMemoryUserRepository()
			val keys = InMemoryKeyDirectory()
			Stores(
				users,
				InMemorySessionRepository(),
				keys,
				InMemoryMessageQueue(),
				InMemoryAccountRegistration(users, keys),
			)
		}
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
				PostgresMessageQueue(db.database),
				PostgresAccountRegistration(db.database)
			) { db.close() }
		}
		else -> throw IllegalArgumentException("STORE must be 'memory' or 'postgres' (got '$store')")
	}
}