plugins {
	alias(libs.plugins.kotlinJvm) apply false
	alias(libs.plugins.kotlinMultiplatform) apply false
	alias(libs.plugins.composeMultiplatform) apply false
	alias(libs.plugins.composeCompiler) apply false
	alias(libs.plugins.androidApplication) apply false
	alias(libs.plugins.androidMultiplatformLibrary) apply false
	alias(libs.plugins.kotlinxSerialization) apply false
}
allprojects {
	group = "com.spiritfenix.veil"
	version = "0.0.1"
}