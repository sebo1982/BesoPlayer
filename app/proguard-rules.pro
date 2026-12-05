# Règles de l'optimiseur (R8) pour BesoPlayer.
#
# 26/11/2026 : optimiseur libéré. Avant, des règles « tout garder » (be.sebo.besoplayer.**, Media3, OkHttp,
# Retrofit, Hilt) lui interdisaient de raccourcir, simplifier ou retirer quoi que ce soit dans ce code
# (developer.android.com/topic/performance/app-optimization/library-optimization). Media3, OkHttp, Retrofit,
# Hilt, Room, WorkManager, Coil et Cast apportent leurs propres règles, réunies d'office par Gradle.
# Ne restent ici que les règles pour ce que l'optimiseur ne peut pas voir : les noms lus par Gson.
#
# RÈGLE D'OR : toute fiche lue ou écrite par Gson garde le nom de ses champs. Ces noms sont écrits dans les
# sauvegardes, le cache des listes sur le disque, les réglages (profils, dossiers épinglés), les ordres entre
# la télé et le téléphone, et lus dans les réponses de Xtream, Stalker, TheMovieDB et Trakt. Renommés, une
# ancienne sauvegarde, un ancien cache ou une télé d'une autre version deviendraient illisibles.
# Une nouvelle fiche passée à Gson hors des paquets ci-dessous doit être ajoutée ici.

-keepattributes Signature, InnerClasses, EnclosingMethod, AnnotationDefault, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, RuntimeInvisibleAnnotations, RuntimeInvisibleParameterAnnotations, *Annotation*

# Numéros de ligne gardés dans les plantages (journal de plantage de l'appli) ; la table de l'optimiseur,
# gardée à chaque version finale, rend les vrais noms (recette besoplayer-plantage-lire.ps1).
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# --- Fiches lues et écrites par Gson : noms des champs et constructeurs intacts -----------------------------
# Données de l'appli (sauvegarde, comptes, favoris, historique, progression, profils, guide, TheMovieDB).
-keep class be.sebo.besoplayer.data.model.** { <fields>; <init>(...); }
# Réponses des fournisseurs (Xtream, épisodes, TheMovieDB find) et interfaces Retrofit.
-keep class be.sebo.besoplayer.data.remote.** { <fields>; <init>(...); }
# Trakt (jetons, recherche, envoi de lecture).
-keep class be.sebo.besoplayer.data.trakt.TraktTokenResponse { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktDeviceCodeResponse { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktMovie { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktShow { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktEpisode { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktIds { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktScrobbleRequest { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktSearchResponse { <fields>; <init>(...); }
# Trakt, historique (02/12/2026) : ajout d'un « vu », réponse, avancement d'une série, file d'attente du « vu ».
-keep class be.sebo.besoplayer.data.trakt.TraktHistorique* { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktAvancement* { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktVuEnAttente { <fields>; <init>(...); }
-keep class be.sebo.besoplayer.data.trakt.TraktVuEpisode { <fields>; <init>(...); }
# Ordres entre la télé et le téléphone (BesoLinkManager.BesoLinkCommand : Play, State, KeyboardState…).
-keep class be.sebo.besoplayer.service.BesoLinkManager$BesoLinkCommand* { <fields>; <init>(...); }
# Dossiers épinglés à l'accueil (réglages).
-keep class be.sebo.besoplayer.viewmodel.PinnedFolder { <fields>; <init>(...); }
# Gson 2.8.5 cherche chaque valeur d'un choix fixe (enum) par le nom de son champ : noms gardés pour ceux de l'appli.
-keepclassmembers enum be.sebo.besoplayer.** { <fields>; }

# --- Gson 2.8.5 ---------------------------------------------------------------------------------------------
# Version ancienne (tirée par converter-gson 2.9.0), sans règles à elle : gardée entière (petite).
-keep class com.google.gson.** { *; }
-dontwarn sun.misc.**
# Types génériques lus par Gson (object : TypeToken<List<PlaylistItem>>() {}) : leur signature doit rester.
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# --- Retrofit 2.9.0 -----------------------------------------------------------------------------------------
# Ses règles intégrées datent d'avant le mode complet de R8 : compléments repris de Retrofit 2.11.
-keepclassmembernames interface * {
    @retrofit2.http.* <methods>;
}
-if interface * { @retrofit2.http.* public *** *(...); }
-keep,allowoptimization,allowshrinking,allowobfuscation class <3>
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-dontwarn retrofit2.**

# Kotlin Result (lu par réflexion dans certains retours de coroutines).
-keep class kotlin.Result { *; }

# OkHttp : avertissements de classes facultatives seulement (ses règles viennent avec lui).
-dontwarn okhttp3.**
-dontwarn okio.**

# Version finale : journaux de mise au point retirés (Log.v, Log.d, Log.i).
# Ils écrivaient des adresses de flux, identifiants compris, dans le journal du téléphone.
# Les avertissements et les erreurs (Log.w, Log.e) restent, pour le diagnostic.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
