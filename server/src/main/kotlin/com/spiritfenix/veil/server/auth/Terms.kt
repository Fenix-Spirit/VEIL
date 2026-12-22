package com.spiritfenix.veil.server.auth

import java.time.Instant

/** Increase this when you publish new terms. */
const val CURRENT_TERMS_VERSION = 1

data class AcceptedTerms(val version: Int, val acceptedAt: Instant)