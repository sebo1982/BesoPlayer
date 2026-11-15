=== FLUX COMPLET STALKER (basé sur le trace réseau) ===

TRACE RÉSEAU CAPTURÉ:
1. GET http://800800.eu/c/version.js
2. GET http://800800.eu/portal.php?type=stb&action=handshake&token=&prehash=0&JsHttpRequest=1-xml
3. GET http://800800.eu/portal.php?type=stb&action=get_profile&hd=1&ver=ImageDescription%3A+0.2.18-r23-250...
4. GET http://800800.eu/portal.php?type=account_info&action=get_main_info&JsHttpRequest=1-xml
5. GET http://800800.eu/portal.php?type=itv&action=get_genres&JsHttpRequest=1-xml
6. GET http://800800.eu/portal.php?type=vod&action=get_categories&JsHttpRequest=1-xml
7. GET http://800800.eu/portal.php?type=series&action=get_categories&JsHttpRequest=1-xml
8. GET http://800800.eu/portal.php?type=itv&action=get_all_channels&JsHttpRequest=1-xml
9. GET http://800800.eu/zbng6q4AJA/Bxp6Fd6uNr/563511 (STREAM)

HEADERS UTILISÉS (STB MAG):
- User-Agent: Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3
- Accept-Encoding: gzip, deflate, br
- Accept: */*
- Connection: close
- Pragma: no-cache
- Cache-Control: no-store, no-cache, must-revalidate
- Cookie: mac=00:1A:79:XX:XX:XX; stb_lang=fr; timezone=Europe/Paris
- Authorization: Bearer <token> (après handshake)

FLUX DE CONNEXION:
┌─────────────────────────────────────────────────────────────┐
│ 1. Handshake                                                │
│    GET /portal.php?type=stb&action=handshake&token=&prehash=0│
│    ← Réponse: {"js": {"token": "ABC123"}}                   │
├─────────────────────────────────────────────────────────────┤
│ 2. Get Profile                                              │
│    GET /portal.php?type=stb&action=get_profile&hd=1&ver=...  │
│    ← Vérifie que le compte est actif                        │
├─────────────────────────────────────────────────────────────┤
│ 3. Account Info                                             │
│    GET /portal.php?type=account_info&action=get_main_info    │
│    ← Infos du compte (expiration, etc.)                     │
├─────────────────────────────────────────────────────────────┤
│ 4. Get Genres (Live TV)                                     │
│    GET /portal.php?type=itv&action=get_genres                │
│    ← Catégories de chaînes                                  │
├─────────────────────────────────────────────────────────────┤
│ 5. Get All Channels                                         │
│    GET /portal.php?type=itv&action=get_all_channels          │
│    ← Liste complète des chaînes avec cmd="ffmpeg http://..."│
├─────────────────────────────────────────────────────────────┤
│ 6. Get VOD Categories                                       │
│    GET /portal.php?type=vod&action=get_categories            │
│    ← Catégories VOD                                         │
├─────────────────────────────────────────────────────────────┤
│ 7. Get Series Categories                                    │
│    GET /portal.php?type=series&action=get_categories         │
│    ← Catégories Séries                                      │
├─────────────────────────────────────────────────────────────┤
│ 8. Create Link (pour lecture)                               │
│    GET /portal.php?type=itv&action=create_link&cmd=...        │
│    ← {"js": {"cmd": "http://.../stream.m3u8"}}              │
├─────────────────────────────────────────────────────────────┤
│ 9. Play Stream                                              │
│    GET http://800800.eu/zbng6q4AJA/Bxp6Fd6uNr/563511         │
│    ← Flux vidéo direct                                      │
└─────────────────────────────────────────────────────────────┘

FICHIERS À METTRE À JOUR:
1. StalkerRepository.kt → StalkerRepository_v2.kt (remplacer)
2. PlayerViewModel.kt → PlayerViewModel_v2.kt (remplacer)
3. M3UAccount.kt (ajouter macAddress + AccountType)

POINTS CLÉS:
- Le handshake retourne un token utilisé dans les requêtes suivantes
- Les chaînes ont un champ "cmd" qui doit être résolu via create_link
- L'URL finale de streaming est obtenue après create_link
- Les headers STB MAG sont obligatoires pour toutes les requêtes
