plugins {
	alias(libs.plugins.kotlinJvm)
	alias(libs.plugins.composeMultiplatform)
	alias(libs.plugins.composeCompiler)
}

dependencies {
	implementation(project(":ui"))
	implementation(libs.compose.ui)
	implementation(libs.kotlinx.coroutines.swing)
	implementation(libs.ktor.client.cio)
}

compose.desktop {
	application {
		mainClass = "com.spiritfenix.veil.desktop.MainKt"
	}
}