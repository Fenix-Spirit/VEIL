package com.spiritfenix.veil.protocol.restdtos.keys

import kotlinx.serialization.Serializable

@Serializable
data class ReplenishPrekeysRequest(
    val oneTimePrekeys: List<OneTimePrekey>
)