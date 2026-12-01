plugins {
	alias(libs.plugins.kotlinMultiplatform)
	alias(libs.plugins.androidMultiplatformLibrary)
}

kotlin {
	android {
		namespace = "com.spiritfenix.veil.crypto"
		compileSdk = 37
		minSdk = 29
		withHostTest {}
		withDeviceTest {
			instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
		}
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
			api(libs.cryptography.core)
			implementation(libs.cryptography.optimal.providers)
			implementation(libs.kotlinx.io.core)
		}
		commonTest.dependencies {
			implementation(kotlin("test"))
			implementation(libs.kotlinx.coroutines.test)
		}
		getByName("androidDeviceTest").dependencies {
			implementation(kotlin("test"))
			implementation(libs.kotlinx.coroutines.test)
			implementation(libs.androidx.test.runner)
			implementation(libs.androidx.test.ext.junit)
		}
		androidMain.dependencies {
			implementation(libs.cryptography.provider.jdk.bc)
		}
	}
}
