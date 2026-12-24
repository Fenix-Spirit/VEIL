plugins {
	alias(libs.plugins.kotlinMultiplatform)
	alias(libs.plugins.androidMultiplatformLibrary)
	alias(libs.plugins.kotlinxSerialization)
}

kotlin {
	android {
		namespace = "com.spiritfenix.veil.client"
		compileSdk = 37
		minSdk = 29
		withHostTest {}
	}
	jvm()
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
			implementation(libs.ktor.client.core)
			implementation(libs.ktor.client.content.negotiation)
			implementation(libs.ktor.serialization)
		}
		commonTest.dependencies {
			implementation(kotlin("test"))
			implementation(libs.kotlinx.coroutines.test)
			implementation(libs.ktor.client.mock)
		}
	}
}
