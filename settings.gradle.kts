pluginManagement {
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
    }
}

rootProject.name = "hydrogenoid"

// core : modèle, formats Hydrogen/MIDI, pont vers le moteur natif (Android + PC)
// ui : interface Compose commune (Android + PC)
// androidApp / desktopApp : applications finales
include(":core", ":ui", ":androidApp", ":desktopApp")
