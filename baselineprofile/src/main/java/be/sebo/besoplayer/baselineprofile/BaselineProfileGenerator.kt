package be.sebo.besoplayer.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Fabrique le profil de démarrage de BesoPlayer (26/11/2026), sur la version « profilage » (sans optimiseur) :
 * ./gradlew :baselineprofile:connectedProfilageAndroidTest
 *   -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=BaselineProfile
 * puis copie des fichiers *-baseline-prof.txt et *-startup-prof.txt (recette besoplayer-banc.ps1 -Action Generer).
 *
 * - Les deux « démarrage » ne contiennent que le lancement jusqu'à l'accueil : ils forment aussi le profil
 *   qui range le code du démarrage en tête du fichier de code (includeInStartupProfile).
 * - Les deux « parcours » ajoutent les écrans courants, côté téléphone et côté télé.
 * L'ordre des noms groupe les essais par affichage : les données ne sont effacées qu'au changement d'affichage.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun a_demarrageTelephone() = rule.collect(packageName = PAQUET, includeInStartupProfile = true) {
        preparerAffichage(Affichage.TELEPHONE)
        pressHome()
        startActivityAndWait()
        attendreAccueil()
    }

    @Test
    fun b_parcoursTelephone() = rule.collect(packageName = PAQUET) {
        preparerAffichage(Affichage.TELEPHONE)
        pressHome()
        startActivityAndWait()
        parcoursTelephone()
    }

    @Test
    fun c_demarrageTele() = rule.collect(packageName = PAQUET, includeInStartupProfile = true) {
        preparerAffichage(Affichage.TELE)
        pressHome()
        startActivityAndWait()
        attendreAccueil()
    }

    @Test
    fun d_parcoursTele() = rule.collect(packageName = PAQUET) {
        preparerAffichage(Affichage.TELE)
        pressHome()
        startActivityAndWait()
        parcoursTele()
    }
}
