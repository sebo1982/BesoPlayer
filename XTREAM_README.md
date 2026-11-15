# BesoPlayer - Support Xtream Codes

## URLs API Xtream Codes utilisées

### 1. Authentification
```
http://<host>:<port>/player_api.php?username=<user>&password=<pass>
```

### 2. Playlist M3U complète
```
http://<host>:<port>/get.php?username=<user>&password=<pass>&type=m3u_plus&output=ts
```

### 3. Chaînes Live (JSON)
```
http://<host>:<port>/player_api.php?username=<user>&password=<pass>&action=get_live_streams
```

### 4. Catégories Live
```
http://<host>:<port>/player_api.php?username=<user>&password=<pass>&action=get_live_categories
```

### 5. VOD Streams
```
http://<host>:<port>/player_api.php?username=<user>&password=<pass>&action=get_vod_streams
```

### 6. Séries
```
http://<host>:<port>/player_api.php?username=<user>&password=<pass>&action=get_series
```

### 7. Streaming direct Live
```
http://<host>:<port>/live/<username>/<password>/<stream_id>.ts
```

### 8. Streaming direct VOD
```
http://<host>:<port>/movie/<username>/<password>/<stream_id>.mp4
```

### 9. EPG (Guide TV)
```
http://<host>:<port>/player_api.php?username=<user>&password=<pass>&action=get_short_epg&stream_id=<id>
```

### 10. XMLTV complet
```
http://<host>:<port>/xmltv.php?username=<user>&password=<pass>
```

## Dépendances Gradle à ajouter

```kotlin
// Retrofit
dependencies {
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.squareup.retrofit2:converter-scalars:2.9.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
}
```

## Fichiers créés

1. **XtreamApiService.kt** - Interface Retrofit avec tous les endpoints
2. **XtreamRepository.kt** - Repository pour gérer les appels API
3. **AccountViewModel.kt** - ViewModel mis à jour avec logique Xtream
4. **AccountMenuScreen_Xtream.kt** - UI avec dialog Xtream + test connexion
5. **XtreamModule.kt** - Module Hilt pour injection de dépendances
