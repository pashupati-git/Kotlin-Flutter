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
    // Flutter's include_flutter.groovy injects project-level repositories for the Flutter engine.
    // Using PREFER_PROJECT allows Gradle to resolve both native dependencies and Flutter AARs seamlessly.
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        google()
        mavenCentral()
        maven(url = "https://storage.googleapis.com/download.flutter.io")
    }
}

rootProject.name = "ServeEasyOps"

include(":app")
include(":core")
include(":feature-bookings")

// Embed the Flutter Service Catalogue module (add-to-app) as :flutter
val flutterIncludeFile = File(settingsDir, "flutter_catalogue/.android/include_flutter.groovy")
if (flutterIncludeFile.exists()) {
    apply(from = flutterIncludeFile)
}
