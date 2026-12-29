plugins {
    `java-library`
    `maven-publish`
    alias(libs.plugins.kotlin.jvm)
}

group = "io.github.yomitsuapp"
version = "1.0"

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
        }
    }
}

kotlin {
    jvmToolchain(17)
    explicitApiWarning()
}

dependencies {
    api(libs.jsoup)
    api(libs.okhttp)
    api(libs.json)
    api(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit.api)
    testImplementation(libs.junit.engine)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test {
    useJUnitPlatform()
}
