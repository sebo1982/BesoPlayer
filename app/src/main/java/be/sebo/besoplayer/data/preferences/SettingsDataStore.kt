package be.sebo.besoplayer.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

import be.sebo.besoplayer.data.model.ReglagesBackup
import be.sebo.besoplayer.data.model.UserProfile
import be.sebo.besoplayer.util.FusionSauvegarde
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class MenuPosition {
    LEFT, RIGHT, TOP, BOTTOM
}

class SettingsDataStore(private val context: Context) {

    private val gson = Gson()

    companion object {
        val MENU_POSITION = stringPreferencesKey("menu_position")
        val FAVORITES = stringSetPreferencesKey("favorites")
        val DEFAULT_PLAYER = stringPreferencesKey("default_player")
        val DEFAULT_AUDIO_LANG = stringPreferencesKey("default_audio_lang")
        val DEFAULT_VIDEO_LANG = stringPreferencesKey("default_video_lang")
        val PIP_ENABLED = booleanPreferencesKey("pip_enabled")
        val TV_MODE_OVERRIDE = stringPreferencesKey("tv_mode_override") // "system", "forced_tv", "forced_mobile"
        val BESOLINK_RECEIVER_ENABLED = booleanPreferencesKey("besolink_receiver_enabled")
        val SERIES_INTRO_DURATIONS = stringPreferencesKey("series_intro_durations") // JSON Map: seriesName -> durationMs
        val AUTO_SKIP_INTROS = booleanPreferencesKey("auto_skip_intros")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val CONSECUTIVE_EPISODES_COUNT = intPreferencesKey("consecutive_episodes_count") // 0 for unlimited
        val LAST_TV_IP = stringPreferencesKey("last_tv_ip")
        val LAST_TV_PORT = intPreferencesKey("last_tv_port")
        val LAST_TV_NAME = stringPreferencesKey("last_tv_name")
        val LAST_TV_MAC = stringPreferencesKey("last_tv_mac")
        val LAST_PLAYING_TITLE = stringPreferencesKey("last_playing_title")
        val LAST_PLAYING_POSITION = longPreferencesKey("last_playing_position")
        val LAST_PLAYING_DURATION = longPreferencesKey("last_playing_duration")
        val PINNED_HOME_FOLDERS = stringSetPreferencesKey("pinned_home_folders")
        val ASPECT_RATIO_MODE = stringPreferencesKey("aspect_ratio_mode")
        val USER_PROFILES_JSON = stringPreferencesKey("user_profiles_json")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val ASK_PROFILE_ON_STARTUP = booleanPreferencesKey("ask_profile_on_startup")
        // Propre à chaque appareil (27/11/2026) : volontairement absent de reglagesPortables et des sauvegardes,
        // pour pouvoir couper la fenêtre sur la télé et la garder sur le téléphone.
        val SHOW_CRASH_REPORT_ON_STARTUP = booleanPreferencesKey("show_crash_report_on_startup")
        // Propre à la télé (07/12/2026), comme le rapport ci-dessus : absent de reglagesPortables et des sauvegardes.
        val RELANCE_REVEIL_TELE = booleanPreferencesKey("relance_reveil_tele")
        // Propre au téléphone (11/12/2026, util/PaysageVideo), comme le rapport ci-dessus : absent de reglagesPortables
        // et des sauvegardes (chaque téléphone garde le sien).
        val PAYSAGE_VIDEO = booleanPreferencesKey("paysage_video")
    }

    val pinnedHomeFolders: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[PINNED_HOME_FOLDERS] ?: emptySet()
    }

    suspend fun addPinnedHomeFolder(folderJson: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[PINNED_HOME_FOLDERS] ?: emptySet()
            prefs[PINNED_HOME_FOLDERS] = current + folderJson
        }
    }

    suspend fun removePinnedHomeFolder(folderJson: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[PINNED_HOME_FOLDERS] ?: emptySet()
            prefs[PINNED_HOME_FOLDERS] = current - folderJson
        }
    }

    /** Retire d'un coup tous les textes enregistrés d'un même épinglé (07/12/2026). */
    suspend fun removePinnedHomeFolders(folderJsons: Set<String>) {
        context.dataStore.edit { prefs ->
            val current = prefs[PINNED_HOME_FOLDERS] ?: emptySet()
            prefs[PINNED_HOME_FOLDERS] = current - folderJsons
        }
    }

    /** Remplace les anciens textes d'un épinglé par le nouveau, en une seule écriture (épinglé deux fois, 07/12/2026). */
    suspend fun replacePinnedHomeFolder(anciens: Set<String>, folderJson: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[PINNED_HOME_FOLDERS] ?: emptySet()
            prefs[PINNED_HOME_FOLDERS] = current - anciens + folderJson
        }
    }

    val aspectRatioMode: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[ASPECT_RATIO_MODE] ?: "auto"
    }

    suspend fun setAspectRatioMode(mode: String) {
        context.dataStore.edit { prefs ->
            prefs[ASPECT_RATIO_MODE] = mode
        }
    }

    val defaultAudioLang: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[DEFAULT_AUDIO_LANG] ?: "system"
    }

    suspend fun setDefaultAudioLang(lang: String) {
        context.dataStore.edit { it[DEFAULT_AUDIO_LANG] = lang }
    }

    val defaultVideoLang: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[DEFAULT_VIDEO_LANG] ?: "system"
    }

    suspend fun setDefaultVideoLang(lang: String) {
        context.dataStore.edit { it[DEFAULT_VIDEO_LANG] = lang }
    }

    val defaultPlayer: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[DEFAULT_PLAYER] ?: "internal"
    }

    suspend fun setDefaultPlayer(packageName: String) {
        context.dataStore.edit { it[DEFAULT_PLAYER] = packageName }
    }

    val menuPosition: Flow<MenuPosition> = context.dataStore.data.map { prefs ->
        MenuPosition.valueOf(prefs[MENU_POSITION] ?: MenuPosition.LEFT.name)
    }

    suspend fun setMenuPosition(position: MenuPosition) {
        context.dataStore.edit { it[MENU_POSITION] = position.name }
    }

    val favorites: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[FAVORITES] ?: emptySet()
    }

    suspend fun toggleFavorite(channelId: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[FAVORITES] ?: emptySet()
            prefs[FAVORITES] = if (current.contains(channelId)) {
                current - channelId
            } else {
                current + channelId
            }
        }
    }

    val isPipEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PIP_ENABLED] ?: true
    }

    suspend fun setPipEnabled(enabled: Boolean) {
        context.dataStore.edit { it[PIP_ENABLED] = enabled }
    }

    val tvModeOverride: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[TV_MODE_OVERRIDE] ?: "ask"
    }

    suspend fun setTvModeOverride(mode: String) {
        context.dataStore.edit { it[TV_MODE_OVERRIDE] = mode }
    }

    val isBesoLinkReceiverEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[BESOLINK_RECEIVER_ENABLED] ?: false
    }

    suspend fun setBesoLinkReceiverEnabled(enabled: Boolean) {
        context.dataStore.edit { it[BESOLINK_RECEIVER_ENABLED] = enabled }
    }

    val seriesIntroDurations: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[SERIES_INTRO_DURATIONS] ?: "{}"
    }

    suspend fun setSeriesIntroDurations(json: String) {
        context.dataStore.edit { it[SERIES_INTRO_DURATIONS] = json }
    }

    val autoSkipIntros: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[AUTO_SKIP_INTROS] ?: false
    }

    suspend fun setAutoSkipIntros(enabled: Boolean) {
        context.dataStore.edit { it[AUTO_SKIP_INTROS] = enabled }
    }

    /**
     * Fenêtre « BesoPlayer s'est fermé la dernière fois » au démarrage qui suit un plantage (27/11/2026).
     * Activée par défaut, comme avant. Coupée, le carnet continue de noter : le rapport attend sur l'appareil
     * et s'affiche au premier démarrage après la remise en marche.
     */
    val showCrashReportOnStartup: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[SHOW_CRASH_REPORT_ON_STARTUP] ?: true
    }

    suspend fun setShowCrashReportOnStartup(enabled: Boolean) {
        context.dataStore.edit { it[SHOW_CRASH_REPORT_ON_STARTUP] = enabled }
    }

    /**
     * « Relancer la chaîne au réveil de la télé » (07/12/2026, util/RepriseReveil) : la chaîne en direct qui jouait à
     * la mise en veille repart quand BesoPlayer revient à l'écran. Activé par défaut, comme depuis le 06/12.
     */
    val relanceReveilTele: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[RELANCE_REVEIL_TELE] ?: true
    }

    suspend fun setRelanceReveilTele(enabled: Boolean) {
        context.dataStore.edit { it[RELANCE_REVEIL_TELE] = enabled }
    }

    /**
     * « Paysage pendant les vidéos » (téléphone, 11/12/2026, util/PaysageVideo) : l'écran passe en paysage dès qu'une
     * vidéo joue, même rotation automatique coupée. Activé par défaut (Sébastien, 11/12/2026 14:34).
     */
    val paysageVideo: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[PAYSAGE_VIDEO] ?: true
    }

    suspend fun setPaysageVideo(enabled: Boolean) {
        context.dataStore.edit { it[PAYSAGE_VIDEO] = enabled }
    }

    val autoPlayNext: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[AUTO_PLAY_NEXT] ?: false
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        context.dataStore.edit { it[AUTO_PLAY_NEXT] = enabled }
    }

    val consecutiveEpisodesCount: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[CONSECUTIVE_EPISODES_COUNT] ?: 0
    }

    suspend fun setConsecutiveEpisodesCount(count: Int) {
        context.dataStore.edit { it[CONSECUTIVE_EPISODES_COUNT] = count }
    }

    val lastTvIp: Flow<String?> = context.dataStore.data.map { it[LAST_TV_IP] }
    val lastTvPort: Flow<Int?> = context.dataStore.data.map { it[LAST_TV_PORT] }
    val lastTvName: Flow<String?> = context.dataStore.data.map { it[LAST_TV_NAME] }
    val lastTvMac: Flow<String?> = context.dataStore.data.map { it[LAST_TV_MAC] }

    suspend fun saveLastTv(ip: String, port: Int, name: String, mac: String? = null) {
        context.dataStore.edit { prefs ->
            prefs[LAST_TV_IP] = ip
            prefs[LAST_TV_PORT] = port
            prefs[LAST_TV_NAME] = name
            if (mac != null) {
                prefs[LAST_TV_MAC] = mac
            }
        }
    }

    val lastPlayingTitle: Flow<String?> = context.dataStore.data.map { it[LAST_PLAYING_TITLE] }
    val lastPlayingPosition: Flow<Long> = context.dataStore.data.map { it[LAST_PLAYING_POSITION] ?: 0L }
    val lastPlayingDuration: Flow<Long> = context.dataStore.data.map { it[LAST_PLAYING_DURATION] ?: 0L }

    suspend fun savePlaybackState(title: String?, position: Long, duration: Long) {
        context.dataStore.edit { prefs ->
            if (title == null) {
                prefs.remove(LAST_PLAYING_TITLE)
            } else {
                prefs[LAST_PLAYING_TITLE] = title
            }
            prefs[LAST_PLAYING_POSITION] = position
            prefs[LAST_PLAYING_DURATION] = duration
        }
    }

    val activeProfileId: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[ACTIVE_PROFILE_ID] ?: UserProfile.DEFAULT_USER.id
    }

    suspend fun setActiveProfileId(id: String) {
        context.dataStore.edit { it[ACTIVE_PROFILE_ID] = id }
    }

    val userProfiles: Flow<List<UserProfile>> = context.dataStore.data.map { prefs ->
        lireProfils(prefs[USER_PROFILES_JSON])
    }

    private fun lireProfils(json: String?): List<UserProfile> {
        if (json.isNullOrBlank()) return listOf(UserProfile.DEFAULT_USER)
        return try {
            val type = object : TypeToken<List<UserProfile>>() {}.type
            gson.fromJson<List<UserProfile>>(json, type) ?: listOf(UserProfile.DEFAULT_USER)
        } catch (e: Exception) {
            listOf(UserProfile.DEFAULT_USER)
        }
    }

    /** Réglages qui suivent la personne d'un appareil à l'autre (sauvegarde) ; null = jamais choisi ici. */
    suspend fun reglagesPortables(): ReglagesBackup = lireReglagesPortables(context.dataStore.data.first())

    private fun lireReglagesPortables(p: Preferences) = ReglagesBackup(
        seriesIntroDurations = p[SERIES_INTRO_DURATIONS],
        autoSkipIntros = p[AUTO_SKIP_INTROS],
        autoPlayNext = p[AUTO_PLAY_NEXT],
        consecutiveEpisodesCount = p[CONSECUTIVE_EPISODES_COUNT],
        defaultAudioLang = p[DEFAULT_AUDIO_LANG],
        defaultVideoLang = p[DEFAULT_VIDEO_LANG],
        askProfileOnStartup = p[ASK_PROFILE_ON_STARTUP]
    )

    /**
     * Complète l'appareil avec une sauvegarde (22/11/2026) : profils absents ajoutés, réglages jamais
     * choisis ici repris, en une seule écriture (FusionSauvegarde : l'appareil gagne toujours).
     * Le profil actif ne change pas. Rend le nombre de profils ajoutés.
     */
    suspend fun completerDepuisSauvegarde(profils: List<UserProfile>?, reglages: ReglagesBackup?): Int {
        var ajoutes = 0
        context.dataStore.edit { prefs ->
            val locaux = lireProfils(prefs[USER_PROFILES_JSON])
            val fusion = FusionSauvegarde.profils(locaux, profils)
            if (fusion !== locaux) {
                prefs[USER_PROFILES_JSON] = gson.toJson(fusion)
                ajoutes = fusion.size - locaux.size
            }
            val r = FusionSauvegarde.reglagesACompleter(lireReglagesPortables(prefs), reglages)
            r.seriesIntroDurations?.let { prefs[SERIES_INTRO_DURATIONS] = it }
            r.autoSkipIntros?.let { prefs[AUTO_SKIP_INTROS] = it }
            r.autoPlayNext?.let { prefs[AUTO_PLAY_NEXT] = it }
            r.consecutiveEpisodesCount?.let { prefs[CONSECUTIVE_EPISODES_COUNT] = it }
            r.defaultAudioLang?.let { prefs[DEFAULT_AUDIO_LANG] = it }
            r.defaultVideoLang?.let { prefs[DEFAULT_VIDEO_LANG] = it }
            r.askProfileOnStartup?.let { prefs[ASK_PROFILE_ON_STARTUP] = it }
        }
        return ajoutes
    }

    suspend fun saveUserProfiles(profiles: List<UserProfile>) {
        val json = gson.toJson(profiles)
        context.dataStore.edit { it[USER_PROFILES_JSON] = json }
    }

    val askProfileOnStartup: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[ASK_PROFILE_ON_STARTUP] ?: false
    }

    suspend fun setAskProfileOnStartup(ask: Boolean) {
        context.dataStore.edit { it[ASK_PROFILE_ON_STARTUP] = ask }
    }
}