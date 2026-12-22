plugins {
	alias(libs.plugins.kotlinJvm)
}

dependencies {
	implementation(project(":protocol"))
	implementation(libs.kotlinx.coroutines.core)
	implementation(libs.ktor.server.core)
	implementation(libs.ktor.server.netty)
	implementation(libs.ktor.serialization)
	implementation(libs.ktor.server.content.negotiation)
	implementation(libs.ktor.server.status.pages)
	implementation(libs.logback)
	implementation(libs.bouncy.castle.jvm)
	implementation(libs.ktor.server.auth)
	implementation(libs.ktor.server.websockets)
	implementation(libs.flyway.core)
	implementation(libs.flyway.postgres)
	implementation(libs.postgres)
	implementation(libs.exposed.core)
	implementation(libs.exposed.jdbc)
	implementation(libs.exposed.java.time)
	implementation(libs.hikari.cp)

	testImplementation(kotlin("test"))
	testImplementation(libs.ktor.server.test.host)
	testImplementation(libs.ktor.client.content.negotiation)
	testImplementation(libs.kotlinx.coroutines.test)
	testImplementation(libs.ktor.client.websockets)
	testImplementation(libs.test.containers.postgres)
}