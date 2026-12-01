pluginManagement {
	repositories {
		google()
		gradlePluginPortal()
		mavenCentral()
	}
}

dependencyResolutionManagement {
	repositories {
		google()
		mavenCentral()
	}
}
rootProject.name = "VEIL"
include(
	":protocol", ":crypto", ":storage", ":client", ":ui",
	":androidApp", ":desktopApp", ":webApp",
	":server", ":integration-tests",
)
