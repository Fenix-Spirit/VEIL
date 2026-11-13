plugins {
	alias(libs.plugins.androidApplication)
	alias(libs.plugins.composeCompiler)
}

android {
	namespace = "com.spiritfenix.veil.android"
	compileSdk = 37

	defaultConfig {
		applicationId = "com.spiritfenix.veil.android"
		minSdk = 29
		targetSdk = 37
	}
	buildFeatures {
		compose = true
	}
}

dependencies {
	implementation(project(":shared"))
}