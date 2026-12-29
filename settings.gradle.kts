pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "yomitsu-parsers"
include("yomitsu-parsers-ksp")
include("yomitsu-parsers-core")
include("yomitsu-sources-comic")
include("yomitsu-sources-novel")
include("yomitsu-sources-anime")
include("yomitsu-sources-donghua")
include("yomitsu-sources-drama")
