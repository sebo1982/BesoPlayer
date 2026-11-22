plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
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
        versionCode = 5
        versionName = "BesPlayertv 0.95 beta"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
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