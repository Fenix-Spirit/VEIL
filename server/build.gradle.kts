plugins {
	alias(libs.plugins.kotlinJvm)
}

dependencies {
	implementation(project(":protocol"))
	implementation(libs.ktor.server.core)
	implementation(libs.ktor.server.netty)
	testImplementation(kotlin("test"))
}