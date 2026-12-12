package com.spiritfenix.veil.server

import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.UserRepository

fun userRepositoryFor(store: String?): UserRepository {
	return when (store) {
		"memory" -> InMemoryUserRepository()
		else -> throw IllegalArgumentException("STORE must be 'memory'(got '$store')")
	}

}