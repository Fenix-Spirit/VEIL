plugins {
	alias(libs.plugins.kotlinJvm)
}

dependencies {
	testImplementation(project(":server"))
	testImplementation(project(":client"))
	testImplementation(kotlin("test"))
	testImplementation(libs.kotlinx.coroutines.test)
}
