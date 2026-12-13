package com.spiritfenix.veil.server.auth

import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.io.encoding.Base64

private val random = SecureRandom()

/**
 * the  raw token is given to the client and never stored or logged
 */
fun newToken(): String {
	val token = ByteArray(32)
	random.nextBytes(token)
	return Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(token)
}

/**
 * the token hash is what gets stored into the database
 */
fun tokenHash(token: String): String =
	MessageDigest.getInstance("SHA-256").digest(token.encodeToByteArray()).toHexString()
