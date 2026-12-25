plugins {
	alias(libs.plugins.kotlinJvm)
}

dependencies {
	testImplementation(project(":server"))
	testImplementation(project(":client"))
	testImplementation(kotlin("test"))
	testImplementation(libs.kotlinx.coroutines.test)
	testImplementation(libs.ktor.client.cio)
	testImplementation(libs.ktor.server.core)
	testImplementation(libs.ktor.server.netty)
}
