package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.PlaylistItem
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * Rappels d'émissions (Sébastien, 08/12/2026 : « lorsque je fais une recherche, je reçois aussi des propositions pour
 * un programme à venir ou dépassé. Pour les programmes à venir, on pourrait créer un rappel qui s'afficherait à l'écran
 * en popup en bas à droite comme les autres avec la possibilité de se rendre au programme via une recherche automatique
 * qui proposerait les liens vers les différents comptes proposant l'émission »).
 *
 * Ses choix (08/12/2026 11:05, « vas-y » pour les propositions) :
 *  - la carte s'affiche [AVANCE_MS] avant le début ;
 *  - chaque appareil garde ses propres rappels (la télé et le téléphone ne partagent rien) ;
 *  - la carte ne s'affiche que si BesoPlayer est ouvert (pas de notification Android).
 *
 * Une émission de la recherche générale porte le nom de sa chaîne tel que le guide l'affiche (EpgRepository
 * .searchPrograms : nom simplifié en capitales, « TF1 », sinon l'identifiant du guide en capitales). « Y aller »
 * retrouve, sur tous les comptes actifs, les chaînes qui mènent à ce guide, par le chemin inverse de celui qu'une
 * chaîne suit pour trouver son programme (GuideProgrammes.cleCanal, puis EpgRepository.resolveChannelId) : son
 * identifiant tvg-id ou son nom simplifié (NomChaine.normaliserPourGuide).
 *
 * Sur la télé, la carte ne prend pas le curseur : OK veut dire « Y aller » et Retour la ferme, où que soit le curseur,
 * comme la fenêtre « épisode suivant » (util/FenetresLecture). Pas pendant une saisie, ni quand une fenêtre est ouverte
 * (elle a ses propres touches).
 */
object RappelsEmissions {

    /** La carte s'affiche 2 minutes avant le début (choix de Sébastien). */
    const val AVANCE_MS = 2 * 60_000L

    /** Elle reste au plus 10 minutes après le début (ou jusqu'à la fin de l'émission si elle vient avant). */
    const val APRES_DEBUT_MS = 10 * 60_000L

    /** Les rappels sont vérifiés toutes les 10 secondes, BesoPlayer ouvert. */
    const val VERIFICATION_MS = 10_000L

    /** Rappels gardés au plus (les plus proches). */
    const val MAX_RAPPELS = 100

    /** Chaînes proposées au plus par « Y aller ». */
    const val MAX_CHAINES = 30

    /** Chaînes lues dans l'index pour chaque nom du guide, avant le tri exact. */
    const val MAX_CANDIDATS = 5_000

    /** Types de l'index qui contiennent des chaînes en direct (les listes M3U mêlent tout, triées ensuite). */
    val TYPES_CHAINES = listOf("live", RechercheComptes.TYPE_M3U, "ALL")

    data class Rappel(
        /** Nom de la chaîne tel que la recherche l'affiche (« TF1 »). */
        val chaine: String,
        val titre: String,
        val debut: Long,
        val fin: Long
    ) {
        val cle: String get() = cle(chaine, debut)
    }

    /** Une chaîne proposée par « Y aller » : la chaîne elle-même et sa ligne (« |FR| TF1 HD · Prime »). */
    data class ChaineProposee(val item: PlaylistItem, val libelle: String)

    /** Fenêtre du choix de la chaîne : en recherche, puis la liste. */
    data class Choix(
        val titre: String,
        val chaine: String,
        val chargement: Boolean,
        val chaines: List<ChaineProposee> = emptyList()
    )

    /** Ce que le guide sait d'une chaîne : son identifiant et tous les noms simplifiés qui y mènent. */
    data class Guide(val id: String, val noms: Set<String>)

    fun cle(chaine: String, debut: Long): String = "${chaine.trim().uppercase()}|$debut"

    fun cle(programme: EpgProgram): String = cle(programme.channelId, programme.startTime)

    fun depuis(programme: EpgProgram): Rappel =
        Rappel(programme.channelId.trim(), programme.title.trim(), programme.startTime, programme.endTime)

    /** Une émission peut recevoir un rappel si elle a une chaîne et n'a pas encore commencé. */
    fun peutRappeler(programme: EpgProgram, maintenant: Long): Boolean =
        programme.channelId.isNotBlank() && programme.startTime > maintenant

    /** Moment où la carte s'affiche. */
    fun moment(rappel: Rappel): Long = rappel.debut - AVANCE_MS

    /** Fin de la carte : 10 minutes après le début, ou la fin de l'émission si elle vient avant. */
    fun finCarte(rappel: Rappel): Long {
        val auPlus = rappel.debut + APRES_DEBUT_MS
        return if (rappel.fin > rappel.debut) minOf(auPlus, rappel.fin) else auPlus
    }

    fun estDu(rappel: Rappel, maintenant: Long): Boolean = maintenant >= moment(rappel) && maintenant < finCarte(rappel)

    fun estPasse(rappel: Rappel, maintenant: Long): Boolean = maintenant >= finCarte(rappel)

    /**
     * Pose le rappel d'une émission, ou le retire s'il existe déjà. Les rappels passés sont oubliés au passage.
     * Retourne la nouvelle liste (rangée par heure) et vrai si le rappel est maintenant posé.
     */
    fun basculer(rappels: List<Rappel>, programme: EpgProgram, maintenant: Long): Pair<List<Rappel>, Boolean> {
        val c = cle(programme)
        val gardes = rappels.filterNot { estPasse(it, maintenant) }
        return if (gardes.any { it.cle == c }) {
            gardes.filterNot { it.cle == c } to false
        } else {
            (gardes + depuis(programme)).sortedBy { it.debut }.take(MAX_RAPPELS) to true
        }
    }

    data class Tri(val aAfficher: Rappel?, val restants: List<Rappel>)

    /**
     * Le rappel à afficher maintenant (le plus proche), retiré de la liste : il ne revient pas après un redémarrage.
     * Les rappels passés (BesoPlayer fermé à l'heure dite) sont oubliés sans carte.
     */
    fun prochain(rappels: List<Rappel>, maintenant: Long): Tri {
        val gardes = rappels.filterNot { estPasse(it, maintenant) }
        val du = gardes.filter { estDu(it, maintenant) }.minByOrNull { it.debut }
        return Tri(du, if (du == null) gardes else gardes.filterNot { it.cle == du.cle })
    }

    /** « Dans 2 min sur TF1 », « Commence maintenant sur TF1 », « Depuis 3 min sur TF1 ». */
    fun quand(rappel: Rappel, maintenant: Long): String {
        val ecart = rappel.debut - maintenant
        val sur = if (rappel.chaine.isBlank()) "" else " sur ${rappel.chaine}"
        return when {
            ecart >= 30_000L -> "Dans ${maxOf(1L, (ecart / 60_000.0).roundToLong())} min$sur"
            ecart > -60_000L -> "Commence maintenant$sur"
            else -> "Depuis ${(-ecart) / 60_000L} min$sur"
        }
    }

    /** « Aujourd'hui », « Demain », sinon « mer. 10/12 ». */
    fun jour(debut: Long, maintenant: Long, fuseau: TimeZone = TimeZone.getDefault()): String {
        fun numero(ms: Long): Long = Calendar.getInstance(fuseau).run {
            timeInMillis = ms
            get(Calendar.YEAR) * 1000L + get(Calendar.DAY_OF_YEAR)
        }
        val auj = Calendar.getInstance(fuseau).apply { timeInMillis = maintenant }
        val dem = (auj.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        return when (numero(debut)) {
            numero(maintenant) -> "Aujourd'hui"
            numero(dem.timeInMillis) -> "Demain"
            else -> SimpleDateFormat("EEE dd/MM", Locale.FRENCH).apply { timeZone = fuseau }.format(Date(debut))
        }
    }

    /** « 20:55 - 21:50 ». */
    fun heures(debut: Long, fin: Long, fuseau: TimeZone = TimeZone.getDefault()): String {
        val f = SimpleDateFormat("HH:mm", Locale.FRENCH).apply { timeZone = fuseau }
        return if (fin > debut) "${f.format(Date(debut))} - ${f.format(Date(fin))}" else f.format(Date(debut))
    }

    /** Message de confirmation, en bas à droite, quand le rappel est posé ou retiré. */
    fun messageBascule(programme: EpgProgram, pose: Boolean, maintenant: Long, fuseau: TimeZone = TimeZone.getDefault()): String {
        val titre = programme.title.trim()
        return if (pose) {
            val quandCommence = jour(programme.startTime, maintenant, fuseau).replaceFirstChar { it.lowercase() }
            val heure = SimpleDateFormat("HH:mm", Locale.FRENCH).apply { timeZone = fuseau }.format(Date(programme.startTime))
            "🔔 Rappel posé : « $titre », $quandCommence à $heure sur ${programme.channelId.trim()} ✅"
        } else {
            "Rappel retiré : « $titre » ✅"
        }
    }

    // --- Enregistrement : une ligne par rappel, champs séparés par une tabulation (pas de Gson : R8 renomme les champs) ---

    fun enTexte(rappels: List<Rappel>): String = rappels.joinToString("\n") { r ->
        listOf(r.debut.toString(), r.fin.toString(), propre(r.chaine), propre(r.titre)).joinToString("\t")
    }

    fun depuisTexte(texte: String?): List<Rappel> = texte.orEmpty().lineSequence().mapNotNull { ligne ->
        val c = ligne.split('\t')
        if (c.size < 4) return@mapNotNull null
        val debut = c[0].trim().toLongOrNull() ?: return@mapNotNull null
        val fin = c[1].trim().toLongOrNull() ?: return@mapNotNull null
        val chaine = c[2].trim()
        if (chaine.isEmpty()) return@mapNotNull null
        Rappel(chaine, c.drop(3).joinToString(" ").trim(), debut, fin)
    }.toList()

    private fun propre(texte: String): String = texte.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    // --- Retrouver les chaînes d'une émission sur tous les comptes ---

    /**
     * Noms à chercher dans l'index : les plus courts suffisent (un nom dont les lettres contiennent celles d'un nom
     * plus court, dans l'ordre, ne trouverait rien de plus). Le suffixe « _4k » ne s'écrit pas dans les titres.
     */
    fun nomsAChercher(noms: Collection<String>): List<String> {
        val bases = noms.map { base(it) }.filter { it.isNotEmpty() }.distinct().sortedBy { it.length }
        val gardes = ArrayList<String>()
        for (b in bases) if (gardes.none { estSousSuite(it, b) }) gardes.add(b)
        return gardes
    }

    /** Motif de l'index : toutes les lettres du nom, dans l'ordre, avec n'importe quoi entre (« %t%f%1% »). */
    fun motif(nom: String): String? {
        val b = base(nom)
        if (b.isEmpty()) return null
        return b.toCharArray().joinToString(separator = "%", prefix = "%", postfix = "%")
    }

    private fun base(nom: String): String = nom.lowercase().removeSuffix("_4k").filter { it in 'a'..'z' || it in '0'..'9' }

    /** Les lettres de [court] sont-elles dans [long], dans l'ordre ? */
    fun estSousSuite(court: String, long: String): Boolean {
        var i = 0
        for (ch in long) if (i < court.length && court[i] == ch) i++
        return i == court.length
    }

    /**
     * Une chaîne de la liste mène-t-elle à ce guide ? Par son identifiant tvg-id (tel quel ou simplifié), ou par son
     * nom simplifié sans l'émission qu'un serveur Enigma y colle. Le nom compte même quand il y a un identifiant :
     * on cherche les chaînes qui diffusent l'émission, pas seulement celles dont le guide est déjà relié.
     */
    fun correspond(titre: String, tvgId: String?, guide: Guide): Boolean {
        val id = tvgId?.trim().orEmpty()
        if (id.isNotEmpty() && (id.equals(guide.id.trim(), ignoreCase = true) || NomChaine.normaliserPourGuide(id) in guide.noms)) {
            return true
        }
        val nom = NomChaine.normaliserPourGuide(NomChaine.sansEmission(titre))
        return nom.isNotEmpty() && nom in guide.noms
    }

    private val PREFIXE_COMPTE = Regex("""^\s*\[[^\]]*]\s*""")

    /** Ligne d'une chaîne dans le choix : « |FR| TF1 HD · Prime » (le nom du compte devant le titre est retiré). */
    fun libelle(titre: String, compte: String?): String {
        val sansEmission = NomChaine.sansEmission(titre).trim()
        val nom = PREFIXE_COMPTE.replace(sansEmission, "").trim().ifEmpty { sansEmission.ifEmpty { titre.trim() } }
        return if (compte.isNullOrBlank()) nom else "$nom · ${compte.trim()}"
    }

    /** Ordre des chaînes proposées : l'ordre des comptes actifs, puis le nom le plus court (« TF1 HD » avant « TF1 HD Backup »). */
    fun <T> ranger(chaines: List<T>, rangCompte: (T) -> Int, nom: (T) -> String): List<T> =
        chaines.sortedWith(compareBy<T>({ rangCompte(it) }, { nom(it).length }, { nom(it).lowercase() }))

    // --- Touches de la télécommande quand la carte est affichée ---

    enum class Touche { OK, RETOUR, AUTRE }

    enum class Geste { Y_ALLER, FERMER, AUCUN }

    fun geste(touche: Touche, carteAffichee: Boolean, saisie: Boolean, fenetreOuverte: Boolean): Geste = when {
        !carteAffichee || saisie || fenetreOuverte -> Geste.AUCUN
        touche == Touche.OK -> Geste.Y_ALLER
        touche == Touche.RETOUR -> Geste.FERMER
        else -> Geste.AUCUN
    }
}
