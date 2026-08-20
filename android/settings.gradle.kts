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

rootProject.name = "OpenMausCompanion"
include(":core")

val sdkDir = System.getenv("ANDROID_HOME")
    ?: System.getenv("ANDROID_SDK_ROOT")
    ?: java.util.Properties().run {
        val local = file("local.properties")
        if (local.exists()) local.inputStream().use { load(it) }
        getProperty("sdk.dir")
    }
if (!sdkDir.isNullOrBlank() && file(sdkDir).isDirectory) {
    include(":app")
}
