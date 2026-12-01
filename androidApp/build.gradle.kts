plugins {
	alias(libs.plugins.androidApplication)
	alias(libs.plugins.composeCompiler)
}

android {
	namespace = "com.spiritfenix.veil"
	compileSdk = 37

	defaultConfig {
		applicationId = "com.spiritfenix.veil"
		minSdk = 29
		targetSdk = 37
	}
	buildFeatures {
		compose = true
	}
}

dependencies {
	implementation(project(":ui"))
}