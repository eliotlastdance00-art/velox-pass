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
        maven {
            url = uri("https://github.com/rustls/rustls-platform-verifier/raw/maven-archive/android-release-support/maven/")
        }
    }
}

rootProject.name = "VeloxPass"
include(
    ":app",
    ":core:model",
    ":core:designsystem",
    ":core:security",
    ":core:data",
    ":feature:auth",
    ":feature:schedule",
    ":feature:sniper",
    ":feature:tickets",
    ":feature:checkout",
    ":feature:vault",
)
