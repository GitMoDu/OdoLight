pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "HomeLight"
include(":app")

// AndroidEmbedded shared library location can be overridden via `android.embedded.dir` in
// Android/HomeLight/local.properties (gitignored); see config-templates/local.properties.example.
val localProps = java.util.Properties().apply {
    val file = file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val configuredAndroidEmbeddedDir = File(
    localProps.getProperty("android.embedded.dir") ?: "C:/Git/AndroidEmbedded/library",
)
val androidEmbeddedLibraryDir = if (
    File(configuredAndroidEmbeddedDir, "library/settings.gradle.kts").exists()
) {
    File(configuredAndroidEmbeddedDir, "library")
} else {
    configuredAndroidEmbeddedDir
}

includeBuild(androidEmbeddedLibraryDir) {
    dependencySubstitution {
        substitute(module("com.dogecoding:android-embedded")).using(project(":"))
    }
}
