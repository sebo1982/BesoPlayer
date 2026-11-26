package be.sebo.besoplayer.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

/**
 * Parcours communs au profil de démarrage et à la mesure du démarrage (26/11/2026).
 *
 * L'appli est lancée sur un émulateur dédié, sans compte : on parcourt les écrans tels qu'ils se dessinent à vide.
 * Le profil ne retient que le NOM du code utilisé (classes et fonctions), jamais les données : il vaut pour
 * tous les appareils et tous les comptes.
 */
/** Version « banc » de l'appli (applicationIdSuffix ".banc") : ses données peuvent être effacées sans risque. */
const val PAQUET = "be.sebo.besoplayer.banc"

/** Affichage choisi au premier lancement (MainActivity, fenêtre « Bienvenue dans BesoPlayer »). */
enum class Affichage(val libelle: String) {
    TELEPHONE("Mode Mobile"),
    TELE("Mode TV")
}

/** Rubriques du menu téléphone, par leur libellé (NavigationMenu : contentDescription = libellé). */
private val RUBRIQUES_TELEPHONE = listOf("Chaînes", "Films", "Séries", "Radio", "Paramètres", "Accueil")

/** Rubriques du menu télé (vu sur l'émulateur le 26/11/2026). Jamais « Fermer » : il ferme l'appli. */
private val RUBRIQUES_TELE = listOf("Chaînes", "Films", "Séries", "Radio", "Comptes", "Réglages", "Accueil")

/** Autorisations demandées au démarrage (MainActivity.checkAndRequestPermissions) : accordées d'avance,
 *  sinon la fenêtre d'Android passe devant l'appli et fausse le parcours et la mesure. */
private val AUTORISATIONS = listOf(
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.READ_MEDIA_VIDEO",
    "android.permission.NEARBY_WIFI_DEVICES",
    "android.permission.ACCESS_LOCAL_NETWORK"
)

/** Affichage en place dans l'appli, pour ce passage du banc d'essai (même processus pour tous les tests). */
private var affichageEnPlace: Affichage? = null

private fun pause(ms: Long) = Thread.sleep(ms)

/**
 * Met l'appli dans l'affichage voulu : données effacées, autorisations accordées, premier lancement, choix du
 * mode, puis arrêt. Ne refait rien si cet affichage est déjà en place.
 * N'efface que la version « banc » (be.sebo.besoplayer.banc), jamais la vraie appli.
 */
fun MacrobenchmarkScope.preparerAffichage(affichage: Affichage) {
    if (affichageEnPlace == affichage) return
    check(PAQUET.endsWith(".banc")) { "Refus : le banc d'essai n'efface que la version « banc »." }
    device.executeShellCommand("pm clear $PAQUET")
    for (autorisation in AUTORISATIONS) {
        device.executeShellCommand("pm grant $PAQUET $autorisation")
    }
    // Bulle d'Android « Viewing full screen » au premier plein écran : déjà vue, sinon elle couvre l'appli.
    device.executeShellCommand("settings put secure immersive_mode_confirmations confirmed")
    pressHome()
    startActivityAndWait()
    device.wait(Until.findObject(By.text("Got it")), 2_000)?.click()
    val choix = device.wait(Until.findObject(By.text(affichage.libelle)), 15_000)
        ?: error("Fenêtre du premier lancement introuvable (« ${affichage.libelle} »)")
    choix.click()
    device.waitForIdle()
    pause(2_000) // le choix s'écrit dans les réglages de l'appli
    killProcess()
    affichageEnPlace = affichage
}

/** Attend que l'accueil soit dessiné : la rubrique « Accueil » du menu (libellé ou description). */
fun MacrobenchmarkScope.attendreAccueil() {
    device.wait(Until.hasObject(By.desc("Accueil")), 8_000) || device.wait(Until.hasObject(By.text("Accueil")), 4_000)
    device.waitForIdle()
}

/** Revient dans l'appli si un geste l'a fermée ou masquée. */
private fun MacrobenchmarkScope.resterDansAppli() {
    if (device.currentPackageName != PAQUET) {
        startActivityAndWait()
        attendreAccueil()
    }
}

private fun MacrobenchmarkScope.ouvrirRubrique(nom: String): Boolean {
    val bouton = device.wait(Until.findObject(By.desc(nom)), 3_000)
        ?: device.wait(Until.findObject(By.text(nom)), 1_000)
        ?: return false
    bouton.click()
    device.waitForIdle()
    pause(1_000)
    return true
}

/** Fait défiler la première zone qui défile, vers le bas puis vers le haut. */
private fun MacrobenchmarkScope.defiler() {
    val zone = device.findObject(By.scrollable(true)) ?: return
    repeat(2) { zone.scroll(Direction.DOWN, 0.8f); pause(400) }
    repeat(2) { zone.scroll(Direction.UP, 0.8f); pause(400) }
}

/** Parcours de l'affichage téléphone : chaque rubrique du menu, défilement des Paramètres. */
fun MacrobenchmarkScope.parcoursTelephone() {
    attendreAccueil()
    for (rubrique in RUBRIQUES_TELEPHONE) {
        if (ouvrirRubrique(rubrique) && rubrique == "Paramètres") defiler()
        resterDansAppli()
    }
}

/**
 * Parcours de l'affichage télé : déplacements à la croix directionnelle (code du curseur et des menus de la
 * télé), puis chaque rubrique. Pas de touche Retour à la racine : elle fermerait l'appli.
 */
fun MacrobenchmarkScope.parcoursTele() {
    attendreAccueil()
    repeat(4) { device.pressDPadDown(); pause(400) }
    repeat(2) { device.pressDPadRight(); pause(400) }
    repeat(2) { device.pressDPadLeft(); pause(400) }
    repeat(4) { device.pressDPadUp(); pause(400) }
    resterDansAppli()
    for (rubrique in RUBRIQUES_TELE) {
        if (ouvrirRubrique(rubrique)) {
            device.pressDPadRight(); pause(400)
            device.pressDPadDown(); pause(400)
            device.pressDPadDown(); pause(400)
            device.pressDPadUp(); pause(400)
            device.pressDPadLeft(); pause(400)
        }
        resterDansAppli()
    }
}
