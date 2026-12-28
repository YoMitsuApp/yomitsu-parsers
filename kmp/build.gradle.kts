plugins {
	kotlin("multiplatform") version "2.2.10"
	id("org.jetbrains.kotlin.plugin.serialization") version "2.2.10"
	`maven-publish`
}

group = "io.github.yomitsuapp"
version = "5.2.0"

kotlin {
	jvmToolchain(17)
	jvm()
	iosArm64()
	iosSimulatorArm64()

	sourceSets {
		commonMain.dependencies {
			implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
			implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
		}
		commonTest.dependencies {
			implementation(kotlin("test"))
		}
	}
}
