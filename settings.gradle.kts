pluginManagement {
    repositories {
        google()
        // Maven Central rate-limits GitHub-hosted runners (HTTP 429). The GCS
        // mirror serves the same artifacts when repo1.maven.org refuses.
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
    }
}
rootProject.name = "trove"
include(":app")
include(":core")
