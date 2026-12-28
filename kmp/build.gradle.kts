plugins {
	kotlin("multiplatform") version "2.2.10"
	id("org.jetbrains.kotlin.plugin.serialization") version "2.2.10"
	`maven-publish`
}

group = "io.github.yomitsuapp"
version = "5.3.0"

kotlin {
	jvmToolchain(17)
	jvm()
	iosArm64()
	iosSimulatorArm64()

	sourceSets {
		commonMain.dependencies {
			implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
			implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
			implementation("com.fleeksoft.ksoup:ksoup:0.2.5")
			implementation("io.ktor:ktor-client-core:3.2.0")
		}
		jvmMain.dependencies {
			implementation("io.ktor:ktor-client-java:3.2.0")
		}
		iosMain.dependencies {
			implementation("io.ktor:ktor-client-darwin:3.2.0")
		}
		commonTest.dependencies {
			implementation(kotlin("test"))
		}
	}
}
