// Banc d'essai de BesoPlayer (26/11/2026) : fabrique le profil de démarrage de l'appli et mesure son démarrage.
// Il ne part jamais dans l'APK. Il s'installe, avec la version « banc » de l'appli (be.sebo.besoplayer.banc),
// sur l'émulateur dédié (ANDROID_SERIAL=emulator-5554) ; recette besoplayer-banc.ps1 :
//   - mesurer : :baselineprofile:connectedBenchmarkAndroidTest (version construite comme la finale)
//   - fabriquer le profil : :baselineprofile:connectedProfilageAndroidTest (version sans optimiseur), puis
//     copie des fichiers obtenus dans app/src/main/baselineProfiles (le dossier que lit AGP).
// Les essais effacent les données de be.sebo.besoplayer.banc (choix du mode au premier lancement), jamais
// celles de la vraie appli.
// Sans le plugin androidx.baselineprofile : voir build.gradle.kts à la racine (conflit avec KSP 2.3.6).
plugins {
    id("com.android.test")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "be.sebo.besoplayer.baselineprofile"
    compileSdk = 37

    defaultConfig {
        minSdk = 28
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Un émulateur n'a pas des horloges stables : sans ceci, Macrobenchmark refuse de mesurer.
        // Les chiffres servent à comparer avant et après sur le même émulateur, pas en valeur absolue.
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }

    // Mêmes noms que les versions du banc d'essai de l'appli (app/build.gradle.kts).
    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        create("profilage") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    targetProjectPath = ":app"
    // Le banc d'essai pilote l'appli de l'extérieur (Macrobenchmark) : il s'instrumente lui-même.
    experimentalProperties["android.experimental.self-instrumenting"] = true

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }
}

// Seules les versions du banc d'essai existent ici (pas de « debug » qui viserait l'appli de mise au point).
androidComponents {
    beforeVariants { variante ->
        variante.enable = variante.buildType == "benchmark" || variante.buildType == "profilage"
    }
}

dependencies {
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.test.uiautomator:uiautomator:2.4.1")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
}
