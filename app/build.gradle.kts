import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
}

// Clés de services intégrées à BesoPlayer (Trakt le 22/11/2026, TheMovieDB le 23/11/2026) : jamais dans le projet
// ni sur GitHub. Elles viennent des réglages Gradle de l'utilisateur (gradle.properties du dossier .gradle, ou
// variables d'environnement ORG_GRADLE_PROJECT_<nom>) :
//   BESOPLAYER_TRAKT_CLIENT_ID, BESOPLAYER_TRAKT_CLIENT_SECRET, BESOPLAYER_TMDB_API_KEY
// et entrent dans l'appli brouillées : jamais en clair dans BuildConfig ni dans l'APK. Ne jamais les afficher ici.
// L'algorithme doit rester identique à util/CleIntegree.kt (vérifié par CleIntegreeTest).
fun masquerCle(valeur: String?, sel: String): String {
    if (valeur.isNullOrBlank()) return ""
    val octets = valeur.trim().toByteArray(Charsets.UTF_8)
    val masque: ByteArray = MessageDigest.getInstance("SHA-256")
        .digest("be.sebo.besoplayer/$sel".toByteArray(Charsets.UTF_8))
    return octets.mapIndexed { i, b: Byte -> "%02x".format((b.toInt() xor masque[i % masque.size].toInt()) and 0xff) }
        .joinToString("")
}
val traktIdBrouille = masquerCle(providers.gradleProperty("BESOPLAYER_TRAKT_CLIENT_ID").orNull, "trakt/id")
val traktSecretBrouille = masquerCle(providers.gradleProperty("BESOPLAYER_TRAKT_CLIENT_SECRET").orNull, "trakt/secret")
val tmdbCleBrouillee = masquerCle(providers.gradleProperty("BESOPLAYER_TMDB_API_KEY").orNull, "tmdb")
if (traktIdBrouille.isEmpty() || traktSecretBrouille.isEmpty()) {
    logger.warn("BesoPlayer : clé Trakt absente (BESOPLAYER_TRAKT_CLIENT_ID et BESOPLAYER_TRAKT_CLIENT_SECRET) : l'appli demandera une clé dans ses réglages.")
}
if (tmdbCleBrouillee.isEmpty()) {
    logger.warn("BesoPlayer : clé TheMovieDB absente (BESOPLAYER_TMDB_API_KEY) : l'appli demandera une clé dans ses réglages.")
}

android {
    namespace = "be.sebo.besoplayer"
    compileSdk = 37

    defaultConfig {
        // Nom de l'appli pour Android et Google Play depuis le 22/11/2026 (Play refuse « com.example »).
        // Le code porte le même nom (namespace ci-dessus), comme Google le recommande (code renommé le 22/11/2026).
        // Changer ce nom fait une AUTRE appli : pas d'installation par-dessus, passage par la sauvegarde.
        applicationId = "be.sebo.besoplayer"
        minSdk = 24
        targetSdk = 37
        // À augmenter à chaque version publiée : un appareil ne voit une mise à jour que si ce numéro monte
        versionCode = 26
        // Numéro seul (26/11/2026, Sébastien) : « À propos » l'affiche sous le nom BesoPlayer (« Version 1.0.12 »),
        // Android aussi dans les réglages de l'appli. Ne pas y remettre le nom de l'appli.
        versionName = "1.0.19"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Clés brouillées (voir masquerCle plus haut) ; vides si elles ne sont pas fournies à la construction.
        buildConfigField("String", "TRAKT_ID_BROUILLE", "\"$traktIdBrouille\"")
        buildConfigField("String", "TRAKT_SECRET_BROUILLE", "\"$traktSecretBrouille\"")
        buildConfigField("String", "TMDB_CLE_BROUILLEE", "\"$tmdbCleBrouillee\"")

        // Mise à jour automatique depuis le dépôt public sebo1982/BesoPlayer (depuis la 1.0.19, util/MiseAJour) :
        // seulement dans la version finale (voir release). Une version Google Play devra la couper (règle de Play).
        buildConfigField("boolean", "MAJ_AUTO", "false")
    }

    signingConfigs {
        create("release") {
            // Les secrets de signature restent hors du projet, dans le fichier
            // gradle.properties du dossier .gradle de l'utilisateur (jamais sur GitHub).
            val fichierCle = providers.gradleProperty("BESOPLAYER_STORE_FILE").orNull
            if (fichierCle != null) {
                storeFile = file(fichierCle)
                storePassword = providers.gradleProperty("BESOPLAYER_STORE_PASSWORD").orNull
                keyAlias = providers.gradleProperty("BESOPLAYER_KEY_ALIAS").orNull
                keyPassword = providers.gradleProperty("BESOPLAYER_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (providers.gradleProperty("BESOPLAYER_STORE_FILE").isPresent) {
                signingConfig = signingConfigs.getByName("release")
            }
            buildConfigField("boolean", "MAJ_AUTO", "true")
        }
        debug {
            isMinifyEnabled = false
        }
        // Versions du banc d'essai (26/11/2026), pour l'émulateur dédié seulement (module :baselineprofile) :
        // nom à part « be.sebo.besoplayer.banc » (les essais effacent ses données : jamais celles de la vraie appli),
        // signature d'essai, profilable par l'outil de mesure (src/<version>/AndroidManifest.xml).
        //   - benchmark : construite comme la version finale (même optimiseur, mêmes règles) -> mesures.
        //   - profilage : même chose SANS optimiseur, pour que le profil garde les vrais noms du code
        //     (l'optimiseur les traduit ensuite dans la version finale).
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".banc"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
            // Jamais remplacée par la version publiée (autre nom, autre signature)
            buildConfigField("boolean", "MAJ_AUTO", "false")
        }
        create("profilage") {
            initWith(getByName("release"))
            applicationIdSuffix = ".banc"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
            buildConfigField("boolean", "MAJ_AUTO", "false")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    // Tests sur ordinateur : les fonctions d'Android (journal…) répondent par défaut au lieu de faire échouer le test.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    
    ksp {
        arg("ksp.incremental", "false")
    }
}

// Profil de démarrage (26/11/2026) : la liste du code utilisé au lancement et dans les parcours courants
// (téléphone et télé), fabriquée par le module :baselineprofile sur un émulateur. Android compile ce code
// d'avance au lieu de l'interpréter : démarrage et menus plus rapides dès le premier lancement.
//   - Fichiers : src/main/baselineProfiles/baseline-prof.txt et startup-prof.txt, repris d'office par AGP à
//     chaque version finale (aucun émulateur nécessaire pour construire). Surtout pas src/main/generated/... :
//     seul le plugin androidx.baselineprofile lit ce dossier-là, AGP l'ignore (constaté le 26/11/2026).
//     Pas dans un dossier « release » non plus : le .gitignore (**/release/) l'écarterait de GitHub.
//   - startup-prof.txt : le code du démarrage est rangé en tête du premier fichier de code (actif d'office
//     depuis AGP 8.3 quand le fichier existe).
//   - Hors Google Play (APK installée à la main), profileinstaller installe le profil au premier lancement et
//     Android le compile au repos (ou tout de suite : adb shell cmd package compile -f -m speed-profile <paquet>).
//   - Le refaire : recette besoplayer-banc.ps1 -Action Generer (émulateur dédié).

dependencies {

    // Compose
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    
    // Lifecycle & ViewModel
    val lifecycleVersion = "2.11.0"
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:$lifecycleVersion")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:$lifecycleVersion")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:$lifecycleVersion")

    // Media3 ExoPlayer
    // Media3 1.9.4 : dernière version suivie par le décodeur FFmpeg de Jellyfin (15/11/2026)
    val media3Version = "1.9.4"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-exoplayer-dash:$media3Version")
    implementation("androidx.media3:media3-exoplayer-rtsp:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-datasource-okhttp:$media3Version")

    // Codecs audio logiciels (FFmpeg, version Jellyfin) en secours du matériel : DTS, TrueHD, AC3, E-AC3, FLAC, ALAC.
    // Sa version suit celle de Media3 : la 1.9.0+1 est construite pour Media3 1.9.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")

    // Hilt (DI)
    val hiltVersion = "2.60.1"
    implementation("com.google.dagger:hilt-android:$hiltVersion")
    ksp("com.google.dagger:hilt-compiler:$hiltVersion")
    implementation("androidx.hilt:hilt-navigation-compose:1.4.0")

    // Image Loading
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")

    // Network
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")

    // Cast
    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("com.google.android.gms:play-services-cast-tv:21.1.1")
    implementation("androidx.mediarouter:mediarouter:1.9.0")
    implementation("androidx.media3:media3-cast:$media3Version")

    // WorkManager
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // Room
    val roomVersion = "2.8.5"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // DataStore
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    // Utils
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // Codes QR fabriqués sur l'appareil (jumelage BesoLink, Trakt), au lieu du service en ligne api.qrserver.com.
    // Project Nayuki, licence MIT, sans dépendance. Version figée : ne pas monter sans relire le code.
    implementation("io.nayuki:qrcodegen:1.8.0")
    // Installe le profil de démarrage au premier lancement quand l'APK ne vient pas de Google Play (26/11/2026).
    // Déjà tirée par Compose ; déclarée pour que sa présence ne dépende pas d'une autre bibliothèque.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    
    // UI TV (si nécessaire)
    implementation("androidx.tv:tv-foundation:1.0.0")
    implementation("androidx.tv:tv-material:1.1.0")

    // Testing
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.squareup.retrofit2:converter-scalars:2.9.0")
    // logging-interceptor retiré le 18/11/2026 : utilisé nulle part dans le code.
}