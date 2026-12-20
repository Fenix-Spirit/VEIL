package com.spiritfenix.veil.server

import com.spiritfenix.veil.server.auth.*
import com.spiritfenix.veil.server.keys.*
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import com.spiritfenix.veil.server.relay.MessageQueue

fun userRepositoryFor(store: String?): UserRepository {
	return when (store) {
		"memory" -> InMemoryUserRepository()
		else -> throw IllegalArgumentException("STORE must be 'memory'(got '$store')")
	}

}
fun sessionRepositoryFor(store: String?): SessionRepository {
	return when (store) {
		"memory" -> InMemorySessionRepository()
		else -> throw IllegalArgumentException("STORE must be 'memory'(got '$store')")
	}
}

fun keyDirectoryFor(store: String?): KeyDirectory {
	return when (store) {
		"memory" -> InMemoryKeyDirectory()
		else -> throw IllegalArgumentException("STORE must be 'memory'(got '$store')")
	}
}

fun messageQueueFor(store: String?): MessageQueue {
	return when (store) {
		"memory" -> InMemoryMessageQueue()
		else -> throw IllegalArgumentException("STORE must be 'memory'(got '$store')")
	}
}