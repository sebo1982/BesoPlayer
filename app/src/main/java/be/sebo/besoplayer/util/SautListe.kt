package be.sebo.besoplayer.util

import android.view.KeyEvent
import kotlin.math.sign

/**
 * Sauts rapides dans une liste de la télé (03/12/2026, Sébastien : « ajouter une barre pour scroller via la
 * télécommande dans les items de chaînes/films/séries/radios… descendre et monter dans la liste sans devoir faire
 * un élément à la fois », « sur la version tv » ; touches CH+ et CH- en plus, sans les chiffres).
 *
 * - La barre (ui/components/BarreDefilementTele.kt), au bord droit de la liste, s'atteint par la flèche droite.
 *   Haut et bas y sautent d'un écran de lignes, plus loin quand la touche reste enfoncée ; OK ou gauche posent le
 *   curseur sur la ligne visée ; Retour le ramène sur la ligne de départ.
 * - CH+ et CH- (et Page haut, Page bas) sautent d'un écran directement depuis une ligne de la liste. CH+ est en haut
 *   de la bascule de la télécommande : il remonte, comme dans Kodi.
 *
 * Logique pure, sans Compose (ChannelListScreen et la barre s'en servent ; tests : SautListeTest).
 */
object SautListe {

    /** Délai minimal entre deux sauts d'une touche tenue : la Bravia (2 Go) garde le temps de dessiner l'écran. */
    const val INTERVALLE_REPETITION_MS = 90L

    /** Un écran de lignes : toutes les lignes affichées moins une, qui reste à l'écran comme repère. */
    fun pas(lignesVisibles: Int): Int = (lignesVisibles - 1).coerceAtLeast(1)

    /**
     * Lignes ENTIÈREMENT à l'écran, chacune donnée par son début et sa taille ([lignes]), la liste montrant de
     * [debutVue] à [finVue]. Une ligne coupée en haut ou en bas, même d'un seul trait, ne compte pas (04/12/2026,
     * vu sur la Bravia : la ligne d'en bas dépassait d'un pixel, la liste se croyait haute de 9 lignes au lieu de 8,
     * et le saut vers la fin s'arrêtait une ligne trop tôt, la dernière ligne visée restant sous le bord de l'écran).
     * Compter trop peu est sans risque : la liste ramène toujours la ligne visée à l'écran.
     */
    fun entieres(lignes: List<Pair<Int, Int>>, debutVue: Int, finVue: Int): Int =
        lignes.count { (debut, taille) -> debut >= debutVue && debut + taille <= finVue }.coerceAtLeast(1)

    /** Touche tenue : plus l'appui dure, plus chaque saut va loin (en écrans). */
    fun ecransParSaut(dureeAppuiMs: Long): Int = when {
        dureeAppuiMs < 1_500L -> 1
        dureeAppuiMs < 3_000L -> 3
        else -> 8
    }

    /** Un premier appui saute toujours ; une répétition (touche tenue) attend [INTERVALLE_REPETITION_MS]. */
    fun sautPermis(repetition: Boolean, maintenant: Long, dernierSaut: Long): Boolean =
        !repetition || maintenant - dernierSaut >= INTERVALLE_REPETITION_MS

    /** Ligne visée après un saut, et première ligne à afficher pour qu'elle garde sa place à l'écran. */
    data class Saut(val cible: Int, val premier: Int)

    /**
     * Saut de [ecrans] écrans dans le sens [sens] (+1 vers le bas, -1 vers le haut) depuis la ligne [depart], la liste
     * montrant [visibles] lignes à partir de [premier], sur [total] lignes. La ligne visée garde la place qu'avait la
     * ligne de départ à l'écran ; aux deux bouts, le saut s'arrête sur la première ou la dernière ligne, toujours visible.
     */
    fun sauter(depart: Int, premier: Int, visibles: Int, total: Int, sens: Int, ecrans: Int = 1): Saut {
        if (total <= 0) return Saut(0, 0)
        val vus = visibles.coerceAtLeast(1)
        val d = depart.coerceIn(0, total - 1)
        val cible = (d + sens.sign * pas(vus) * ecrans.coerceAtLeast(1)).coerceIn(0, total - 1)
        val place = (d - premier).coerceIn(0, vus - 1)
        val premierMax = (total - vus).coerceAtLeast(0)
        return Saut(cible, (cible - place).coerceIn(0, premierMax))
    }

    /** Rond de la barre : son début et sa taille, en fraction de la hauteur de la barre. */
    data class Rond(val debut: Float, val taille: Float)

    /**
     * Rond d'une liste qui montre [visibles] lignes à partir de [premier] (fractions permises pour un défilement
     * fluide) sur [total] lignes. Jamais plus petit que [tailleMin], pour rester visible dans une liste de milliers
     * de films.
     */
    fun rond(premier: Float, visibles: Float, total: Int, tailleMin: Float = 0.06f): Rond {
        if (total <= 0 || visibles >= total) return Rond(0f, 1f)
        val taille = (visibles / total).coerceIn(tailleMin, 1f)
        val course = (total - visibles).coerceAtLeast(1f)
        val avance = (premier / course).coerceIn(0f, 1f)
        return Rond(avance * (1f - taille), taille)
    }

    /** « 1 240 / 5 630 » : place de la ligne (à partir de 1) et nombre de lignes, chiffres groupés à la française. */
    fun position(index: Int, total: Int): String = "${groupes(index + 1)} / ${groupes(total)}"

    private fun groupes(n: Int): String {
        val chiffres = n.coerceAtLeast(0).toString()
        val texte = StringBuilder()
        chiffres.forEachIndexed { i, c ->
            if (i > 0 && (chiffres.length - i) % 3 == 0) texte.append(' ')
            texte.append(c)
        }
        return texte.toString()
    }

    /** Sens du saut d'une touche de la liste : CH+ et Page haut remontent, CH- et Page bas descendent ; sinon null. */
    fun sensDeTouche(codeAndroid: Int): Int? = when (codeAndroid) {
        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> -1
        KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> 1
        else -> null
    }

    /** Ce que fait une touche quand la barre a le curseur. */
    enum class Geste { MONTER, DESCENDRE, POSER, ANNULER, AUTRE }

    /**
     * Haut et bas (et CH, Page) sautent ; OK et gauche posent le curseur sur la ligne visée ; Retour ramène à la
     * ligne de départ ; le reste (droite, menu, lecture…) suit son chemin habituel.
     */
    fun gesteBarre(codeAndroid: Int): Geste = when (codeAndroid) {
        KeyEvent.KEYCODE_DPAD_UP -> Geste.MONTER
        KeyEvent.KEYCODE_DPAD_DOWN -> Geste.DESCENDRE
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_DPAD_LEFT -> Geste.POSER
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> Geste.ANNULER
        else -> when (sensDeTouche(codeAndroid)) {
            -1 -> Geste.MONTER
            1 -> Geste.DESCENDRE
            else -> Geste.AUTRE
        }
    }

    /** Une ligne de la liste, telle que ChannelListScreen la dessine. */
    sealed interface Ligne {
        /** Le dossier n° [rang] (folders). */
        data class Dossier(val rang: Int) : Ligne
        /** L'en-tête du groupe n° [groupe]. */
        data class EnTete(val groupe: Int) : Ligne
        /** L'élément n° [rang] du groupe n° [groupe] ; [groupe] = -1 dans une liste à plat. */
        data class Element(val groupe: Int, val rang: Int) : Ligne
    }

    /**
     * Ligne n° [index] : d'abord [dossiers] dossiers ; puis, liste à plat ([aPlat] non nul), ses éléments ; sinon,
     * groupe par groupe, son en-tête puis ses éléments affichés ([affiches] : nombre d'éléments montrés de chaque
     * groupe, 0 s'il est fermé). Null hors de la liste.
     */
    fun ligne(index: Int, dossiers: Int, aPlat: Int?, affiches: List<Int>): Ligne? {
        if (index < 0) return null
        if (index < dossiers) return Ligne.Dossier(index)
        var reste = index - dossiers
        if (aPlat != null) return if (reste < aPlat) Ligne.Element(-1, reste) else null
        affiches.forEachIndexed { groupe, nombre ->
            if (reste == 0) return Ligne.EnTete(groupe)
            reste -= 1
            if (reste < nombre) return Ligne.Element(groupe, reste)
            reste -= nombre
        }
        return null
    }
}
