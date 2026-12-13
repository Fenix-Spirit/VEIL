package com.spiritfenix.veil.server

import com.spiritfenix.veil.server.auth.*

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