rootProject.name = "autodrop"

pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases/")
        maven("https://maven.kikugie.dev/releases")
    }
}

plugins {
    id("dev.kikugie.stonecutter") version "0.9"
}

stonecutter {
    kotlinController = true
    centralScript = "build.gradle.kts"
    shared {
        version("26.1-fabric", "26.1")
        version("26.1-neoforge", "26.1")
        version("26.2-fabric", "26.2")
        version("26.2-neoforge", "26.2")
        version("26.3-fabric", "26.3")
        version("26.3-neoforge", "26.3")
        version("26.4-fabric", "26.4")
        version("26.4-neoforge", "26.4")
        vcsVersion = "26.1-fabric"
    }
    create(rootProject)
}
