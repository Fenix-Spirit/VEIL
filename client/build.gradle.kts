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
			api(project(":storage"))
			api(libs.kotlinx.coroutines.core)
			api(libs.ktor.client.core)
			implementation(libs.ktor.client.content.negotiation)
			implementation(libs.ktor.serialization)
			api(libs.lifecycle.viewmodel)
			api(libs.koin.core)
		}
		commonTest.dependencies {
			implementation(kotlin("test"))
			implementation(libs.kotlinx.coroutines.test)
			implementation(libs.ktor.client.mock)
		}
	}
}
