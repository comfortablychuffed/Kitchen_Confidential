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

rootProject.name = "KitchenConfidential"

// core: everything that isn't Android (food names, amounts, swaps, recipes, dates). Plain Kotlin, tested on any computer.
// tools: makes the data files packed into the app (run by the build on GitHub).
// app: the screens, the camera, storage and notifications.
include(":core", ":tools", ":app")
