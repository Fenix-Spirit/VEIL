package com.spiritfenix.veil.server.relay

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.uuid.Uuid

class ConnectionRegistry {
	private val mutex = Mutex()
	private val connections = mutableMapOf<Uuid, Connection>()

	/** Registers [connection] for [userId]; returns the connection it replaced, if any (the caller closes it). */
	suspend fun register(userId: Uuid, connection: Connection): Connection? = mutex.withLock {
		connections.put(userId, connection)
	}
	/** Removes [connection] only if it is still the registered one. */
	suspend fun unregister(userId: Uuid, connection: Connection) = mutex.withLock {
		connections[userId]?.let { oldConnection ->
			if (oldConnection === connection) {
				connections.remove(userId)
			}
		}
	}
	suspend fun find(userId: Uuid): Connection? = mutex.withLock {
		connections[userId]
	}
}