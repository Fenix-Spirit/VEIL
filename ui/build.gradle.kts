plugins {
	alias(libs.plugins.kotlinMultiplatform)
	alias(libs.plugins.androidMultiplatformLibrary)
	alias(libs.plugins.composeMultiplatform)
	alias(libs.plugins.composeCompiler)
}

kotlin {
	android {
		namespace = "com.spiritfenix.veil.ui"
		compileSdk = 37
		minSdk = 29
		androidResources { enable = true }
	}
	jvm()
	wasmJs {
		browser()
		binaries.executable()
	}

	sourceSets {
		commonMain.dependencies {
			api(project(":client"))
			implementation(libs.compose.components.resources)
			implementation(libs.compose.runtime)
			implementation(libs.compose.foundation)
			implementation(libs.compose.material3)
			implementation(libs.koin.compose)
			implementation(libs.kotlinx.dateTime)
		}
		jvmTest.dependencies {
			implementation(kotlin("test"))
			implementation(libs.compose.ui)
			implementation(libs.compose.ui.test)
		}
	}
}
