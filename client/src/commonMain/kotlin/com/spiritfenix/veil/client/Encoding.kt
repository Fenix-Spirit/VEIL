package com.spiritfenix.veil.client

import kotlin.io.encoding.Base64

private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

internal fun ByteArray.toBase64(): String = base64.encode(this)
internal fun String.base64ToBytes(): ByteArray = base64.decode(this)