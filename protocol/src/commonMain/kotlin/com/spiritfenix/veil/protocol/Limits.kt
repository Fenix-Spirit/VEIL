package com.spiritfenix.veil.protocol

/**
 * Largest WebSocket frame, in bytes, that either side accepts.
 * Proposed value from Protocol.md; it must leave room for the largest padded message (see LimitsTest).
 */
const val MAX_FRAME_BYTES = 32 * 1024