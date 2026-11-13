plugins {
	alias(libs.plugins.kotlinJvm)
}

dependencies {
	implementation(project(":shared"))
	implementation(libs.ktor.server.core)
	implementation(libs.ktor.server.netty)
	testImplementation(kotlin("test"))
}