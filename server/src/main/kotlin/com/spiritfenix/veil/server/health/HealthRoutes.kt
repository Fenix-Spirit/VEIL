package com.spiritfenix.veil.server.health

import io.ktor.server.response.respondText
import io.ktor.server.routing.*

fun Route.healthRoutes() {
    get("/health") {
        call.respondText("OK")
    }
}