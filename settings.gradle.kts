pluginManagement {
    repositories {
        google {
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "BesoPlayer"
include(":app")
// Banc d'essai (26/11/2026) : fabrique le profil de démarrage de l'appli et mesure son démarrage.
// Ne part jamais dans l'APK ; se lance sur un émulateur ou un appareil branché.
include(":baselineprofile")
 