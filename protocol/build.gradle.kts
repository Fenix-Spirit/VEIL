plugins {
	alias(libs.plugins.kotlinMultiplatform)
	alias(libs.plugins.androidMultiplatformLibrary)
}

kotlin {
	android {
		namespace = "com.spiritfenix.veil.protocol"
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
		commonTest.dependencies {
			implementation(kotlin("test"))
		}
	}
}
