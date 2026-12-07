package be.sebo.besoplayer.util

/**
 * Barre de lecture discrète du téléphone (Sébastien, 05/12/2026 : « peux tu rendre la barre de lecture plus
 * discrète » et « peux tu réduire la visibilité à 10 sec au lieu de 15 sec »).
 *
 * Plus de cadre noir : un dégradé qui monte du bas de l'image. Le nom de ce qui joue et l'émission en cours tiennent
 * sur une seule ligne, « TF1 HD · Grands reportages », au lieu de deux lignes l'une sous l'autre.
 * La télé suit le même modèle depuis le 07/12/2026 (Sébastien : « rendre plus discrète la barre de lecture comme sur
 * le téléphone ») : TvPlaybackControls, en une bande comme le téléphone couché, avec le même délai.
 */
object BarreLecture {

    /** La barre et le menu du haut se cachent après 10 s sans geste sur la vidéo (15 s avant le 05/12/2026). */
    const val DELAI_MASQUAGE_MS = 10_000L

    /** Entre le nom de ce qui joue et l'émission, comme dans la notification. */
    const val SEPARATEUR = " · "

    /** La ligne du haut de la barre : [titre] en gras, puis [emission] plus pâle quand il y en a une. */
    data class Ligne(val titre: String, val emission: String?) {
        val vide: Boolean get() = titre.isEmpty() && emission == null
        val texte: String get() = if (emission == null) titre else titre + SEPARATEUR + emission
    }

    /**
     * Compose la ligne du haut. L'émission n'est ajoutée que si elle a un titre et qu'elle ne répète pas le nom de
     * la chaîne (certains guides donnent le nom de la chaîne comme émission). Sans nom, l'émission prend sa place.
     * Les deux textes passent par [sansParenthesesVides].
     */
    fun ligne(titre: String?, emission: String?): Ligne {
        val t = sansParenthesesVides(titre)
        val e = sansParenthesesVides(emission).takeIf { it.isNotEmpty() && !it.equals(t, ignoreCase = true) }
        return if (t.isEmpty() && e != null) Ligne(e, null) else Ligne(t, e)
    }

    private val PARENTHESES_VIDES = Regex("""\(\s*\)""")
    private val ESPACES = Regex("""\s{2,}""")

    /**
     * Titre AFFICHÉ sans parenthèses vides (Sébastien, 07/12/2026 : « |FR| Power : Nemesis () S01 E08 », « le FR
     * reste mais les parenthèses peuvent partir ») : « |FR| Power : Nemesis S01 E08 ». Le fournisseur donne une
     * année vide. Seulement à l'affichage : le titre mis en forme (TitresMedia.getFormattedTitleForItem, cleanTitle)
     * sert aussi aux identifiants de progression et ne doit pas changer.
     */
    fun sansParenthesesVides(texte: String?): String =
        texte.orEmpty().replace(PARENTHESES_VIDES, " ").replace(ESPACES, " ").trim()
}
