plugins {
	alias(libs.plugins.kotlinJvm)
}

dependencies {
	implementation(project(":protocol"))
	implementation(libs.ktor.server.core)
	implementation(libs.ktor.server.netty)
	implementation(libs.ktor.serialization)
	implementation(libs.ktor.server.content.negotiation)
	implementation(libs.logback)

	testImplementation(kotlin("test"))
	testImplementation(libs.ktor.server.test.host)
}