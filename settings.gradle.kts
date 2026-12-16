pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://maven.mozilla.org/maven2/") {
            content { includeGroupByRegex("org\\.mozilla\\..*") }
        }
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "SearchMaster"

include(":app")
include(":core:common")
include(":core:designsystem")
include(":core:importer")
include(":core:data")
include(":engine:api")
include(":engine:gecko")
include(":engine:adblock")
include(":feature:browser")
include(":feature:tabs")
include(":feature:settings")
include(":feature:library")
include(":architecture-tests")
