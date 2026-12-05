package com.spiritfenix.veil.protocol

import kotlinx.serialization.json.Json
/**
 *  encodeDefaults - Used to prevent future failures after changing defaults
 *
 *  explicitNulls - If a value is null it will be omitted, saving bytes in sent/received messages
 *
 *  ignoreUnknownKeys - Avoids errors when receiving messages with unknown keys and protects against future changes
 *
 *  classDiscriminator - Using the 'type' to make sure that if default changes nothing breaks
 */
val ProtocolJson: Json = Json{
	encodeDefaults = true
	explicitNulls = false
	ignoreUnknownKeys = true
	classDiscriminator = "type"
	coerceInputValues = true
}