package com.spiritfenix.veil.server.relay

import com.spiritfenix.veil.protocol.ServerFrame
import kotlin.uuid.Uuid

interface Connection {
	val sessionId: Uuid
	val deviceId: Uuid

	/** Pushes a frame; returns false if the connection is already gone. Never throws for a closed connection. */
	suspend fun send(frame: ServerFrame): Boolean
	suspend fun close()
}