package com.spiritfenix.veil.server.auth

import java.time.Duration

data class AuthConfig(
	val accessTtl: Duration,
	val refreshTtl: Duration
) {
	init {
		require(accessTtl > Duration.ZERO) { "accessTtl must be greater than zero" }
		require(refreshTtl > Duration.ZERO) { "refreshTtl must be greater than zero" }
		require(accessTtl < refreshTtl) { "accessTtl must be less than refreshTtl" }
	}
}