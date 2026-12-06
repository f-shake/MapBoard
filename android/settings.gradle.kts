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
        // ArcGIS Maps SDK for Kotlin 只发布在 Esri 自己的仓库，Maven Central 没有
        maven("https://esri.jfrog.io/artifactory/arcgis")
    }
}

rootProject.name = "mapboard-android"
include(":contract", ":domain", ":data", ":app")
include(":baselineprofile")

