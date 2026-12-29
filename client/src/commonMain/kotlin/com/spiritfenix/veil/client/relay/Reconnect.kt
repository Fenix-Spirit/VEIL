package com.spiritfenix.veil.client.relay

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal fun reconnectDelay(attempt: Int): Duration {
	return minOf(1 shl minOf(attempt, 5), 30).seconds
}