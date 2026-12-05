package com.spiritfenix.veil.protocol

import kotlinx.serialization.Serializable

/**
 * @property UNKNOWN_ERROR must never be sent by the server, only for errors that the client doesn't recognize
 */
@Serializable
enum class ErrorCode {
	WRONG_VERSION,
	MALFORMED_FRAME,
	UNAUTHENTICATED,
	SIZE_EXCEEDED,
	TOO_MANY_REQUESTS,
	INTERNAL_ERROR,
	UNKNOWN_ERROR
}