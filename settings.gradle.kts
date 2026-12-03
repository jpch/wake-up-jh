pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google(); mavenCentral()
        // JitPack only serves RootEncoder (pinned version, AAR SHA-256 checked in app/build.gradle.kts).
        exclusiveContent {
            forRepository { maven("https://jitpack.io") { name = "JitPack" } }
            filter { includeGroup("com.github.pedroSG94.RootEncoder") }
        }
    }
}
rootProject.name = "MotionWake"
include(":app")
