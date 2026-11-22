package com.example.besoplayer.util

import com.example.besoplayer.data.model.BackupData
import com.example.besoplayer.data.model.ReglagesBackup
import com.example.besoplayer.data.model.UserProfile
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Passage vers l'appli au nouveau nom interne (22/11/2026) : la sauvegarde doit ramener les profils
 * (la progression est rangée par profil) et les réglages qui suivent la personne, sans jamais remplacer
 * ce que l'appareil a déjà (la même sauvegarde part aussi du téléphone vers la télé).
 */
class FusionSauvegardeTest {

    private val usine = listOf(UserProfile.DEFAULT_USER)
    private val principalRenomme = UserProfile.DEFAULT_USER.copy(name = "Seb", avatarColorHex = "#E91E63")
    private val enfants = UserProfile(id = "a1b2", name = "Enfants", avatarColorHex = "#4CAF50")
    private val invite = UserProfile(id = "c3d4", name = "Invité")

    @Test
    fun appareilVide_reprendTousLesProfilsAvecLeursIdentifiants() {
        val apres = FusionSauvegarde.profils(usine, listOf(principalRenomme, enfants, invite))
        assertEquals(listOf(principalRenomme, enfants, invite), apres)
        // Même identifiant qu'avant : la progression restaurée de ce profil redevient visible.
        assertEquals("a1b2", apres[1].id)
    }

    @Test
    fun profilDejaPresent_nEstJamaisRemplace() {
        val local = listOf(UserProfile.DEFAULT_USER, enfants.copy(name = "Les petits"))
        val apres = FusionSauvegarde.profils(local, listOf(UserProfile.DEFAULT_USER, enfants, invite))
        assertEquals(listOf(UserProfile.DEFAULT_USER, enfants.copy(name = "Les petits"), invite), apres)
    }

    @Test
    fun principalModifieIci_gardeSonNom() {
        val local = listOf(UserProfile.DEFAULT_USER.copy(name = "Salon"))
        val apres = FusionSauvegarde.profils(local, listOf(principalRenomme))
        assertSame(local, apres)
    }

    @Test
    fun ancienneSauvegardeOuRienDeNeuf_rendLaListeDOrigine() {
        assertSame(usine, FusionSauvegarde.profils(usine, null))
        assertSame(usine, FusionSauvegarde.profils(usine, emptyList()))
        assertSame(usine, FusionSauvegarde.profils(usine, listOf(UserProfile.DEFAULT_USER)))
    }

    @Test
    fun identifiantVideOuEnDouble_ignore() {
        val apres = FusionSauvegarde.profils(usine, listOf(enfants, enfants.copy(name = "Doublon"), UserProfile(id = "", name = "Sans id")))
        assertEquals(listOf(UserProfile.DEFAULT_USER, enfants), apres)
    }

    @Test
    fun reglages_appareilVierge_toutEstRepris() {
        val sauvegarde = ReglagesBackup(
            seriesIntroDurations = "{\"MobLand\":85000}",
            autoSkipIntros = true,
            autoPlayNext = true,
            consecutiveEpisodesCount = 3,
            defaultAudioLang = "fr",
            defaultVideoLang = "fr",
            askProfileOnStartup = true
        )
        assertEquals(sauvegarde, FusionSauvegarde.reglagesACompleter(ReglagesBackup(), sauvegarde))
    }

    @Test
    fun reglages_dejaChoisisIci_neBougentPas() {
        val local = ReglagesBackup(autoSkipIntros = false, consecutiveEpisodesCount = 0, defaultAudioLang = "en")
        val sauvegarde = ReglagesBackup(autoSkipIntros = true, autoPlayNext = true, consecutiveEpisodesCount = 3, defaultAudioLang = "fr")
        val aEcrire = FusionSauvegarde.reglagesACompleter(local, sauvegarde)
        assertEquals(ReglagesBackup(autoPlayNext = true), aEcrire)
        assertEquals(ReglagesBackup(), FusionSauvegarde.reglagesACompleter(local, null))
    }

    @Test
    fun dureesDeGenerique_completeesSerieParSerie_lAppareilGagne() {
        val apres = FusionSauvegarde.dureesGeneriques("{\"MobLand\":60000}", "{\"MobLand\":85000,\"Dr Death\":42000}")
        assertEquals("{\"MobLand\":60000,\"Dr Death\":42000}", apres)
        // Appareil vierge : valeurs recopiées telles quelles (pas de 85000.0).
        assertEquals("{\"MobLand\":85000}", FusionSauvegarde.dureesGeneriques(null, "{\"MobLand\":85000}"))
        assertEquals("{\"MobLand\":85000}", FusionSauvegarde.dureesGeneriques("{}", "{\"MobLand\":85000}"))
    }

    @Test
    fun dureesDeGenerique_rienAEcrire() {
        assertNull(FusionSauvegarde.dureesGeneriques("{\"MobLand\":60000}", "{\"MobLand\":85000}"))
        assertNull(FusionSauvegarde.dureesGeneriques("{\"MobLand\":60000}", "{}"))
        assertNull(FusionSauvegarde.dureesGeneriques("{\"MobLand\":60000}", null))
        assertNull(FusionSauvegarde.dureesGeneriques("{\"MobLand\":60000}", "pas du json"))
        // Durées de l'appareil illisibles : on n'écrase pas ce qu'on ne sait pas lire.
        assertNull(FusionSauvegarde.dureesGeneriques("[1,2]", "{\"MobLand\":85000}"))
    }

    @Test
    fun fichierDeSauvegarde_nouveauEtAncien_seRelisent() {
        val gson = Gson()
        val complete = BackupData(profiles = listOf(principalRenomme, enfants), reglages = ReglagesBackup(autoSkipIntros = true))
        val relue = gson.fromJson(gson.toJson(complete), BackupData::class.java)
        assertEquals(complete.profiles, relue.profiles)
        assertEquals(complete.reglages, relue.reglages)
        // Sauvegarde faite par une version d'avant : les nouveaux champs restent vides, rien ne casse.
        val ancienne = gson.fromJson("{\"version\":1,\"history\":[]}", BackupData::class.java)
        assertNull(ancienne.profiles)
        assertNull(ancienne.reglages)
        assertSame(usine, FusionSauvegarde.profils(usine, ancienne.profiles))
    }
}
