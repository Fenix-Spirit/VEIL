plugins {
	alias(libs.plugins.kotlinMultiplatform)
	alias(libs.plugins.androidMultiplatformLibrary)
	alias(libs.plugins.composeMultiplatform)
	alias(libs.plugins.composeCompiler)
}

kotlin {
	android {
		namespace = "com.spiritfenix.veil.shared"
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
		browser{
			testTask {
				useKarma {
					useFirefoxHeadless()
				}
			}
		}
		binaries.executable()
	}

	sourceSets {
		commonMain.dependencies {
			implementation(libs.compose.runtime)
			implementation(libs.compose.foundation)
			implementation(libs.compose.material3)
			implementation(libs.cryptography.core)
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
tasks.configureEach {
	if (name == "copyAndroidDeviceTestComposeResourcesToAndroidAssets") enabled = false
}