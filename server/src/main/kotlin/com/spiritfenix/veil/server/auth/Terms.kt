package com.spiritfenix.veil.server.auth

import java.time.Instant

data class AcceptedTerms(val version: Int, val acceptedAt: Instant)