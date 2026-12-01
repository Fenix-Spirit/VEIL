plugins {
	alias(libs.plugins.kotlinMultiplatform)
	alias(libs.plugins.androidMultiplatformLibrary)
}

kotlin {
	android {
		namespace = "com.spiritfenix.veil.client"
		compileSdk = 37
		minSdk = 29
		withHostTest {}
	}
	jvm()
	@OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
	wasmJs {
		browser {
			testTask {
				useKarma {
					useFirefoxHeadless()
				}
			}
		}
	}

	sourceSets {
		commonMain.dependencies {
			api(project(":protocol"))
			implementation(project(":crypto"))
			implementation(project(":storage"))
			implementation(libs.kotlinx.coroutines.core)
		}
		commonTest.dependencies {
			implementation(kotlin("test"))
			implementation(libs.kotlinx.coroutines.test)
		}
	}
}
