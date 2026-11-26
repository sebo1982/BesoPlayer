// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    id("com.android.application") version "9.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("com.google.dagger.hilt.android") version "2.60.1" apply false
    id("com.google.devtools.ksp") version "2.3.6" apply false
    // Banc d'essai du profil de démarrage (26/11/2026), module :baselineprofile.
    // Sans le plugin androidx.baselineprofile : avec KSP 2.3.6, ses versions de mesure ajoutées d'office
    // cassaient la préparation de KSP (« Illegal char <?> … app\provider(?) »).
    id("com.android.test") version "9.5.2" apply false
}