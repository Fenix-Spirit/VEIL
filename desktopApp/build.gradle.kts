plugins {
	alias(libs.plugins.kotlinJvm)
	alias(libs.plugins.composeMultiplatform)
	alias(libs.plugins.composeCompiler)
}

dependencies {
	implementation(project(":ui"))
	implementation(compose.desktop.currentOs)
}

compose.desktop {
	application {
		mainClass = "com.spiritfenix.veil.desktop.MainKt"
	}
}