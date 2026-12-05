package be.sebo.besoplayer.data.trakt

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import be.sebo.besoplayer.util.TraktVu
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

// File d'attente à part de la connexion Trakt : elle survit à une déconnexion et n'entre pas dans les sauvegardes.
private val Context.traktVuDataStore by preferencesDataStore(name = "trakt_vu_attente")

/**
 * Envoie à l'historique Trakt les « vu » marqués à la main (02/12/2026, règles dans util/TraktVu).
 * Rien ne part si aucun compte Trakt n'est relié sur l'appareil. Pour chaque film ou série : le titre est reconnu
 * sur Trakt (numéro TheMovieDB ou IMDb, sinon titre et année), puis on lit ce que l'historique a déjà, et on envoie
 * seulement le reste. Ce qui n'a pas pu partir (réseau, Trakt en panne) attend et repart à l'ouverture suivante.
 */
@Singleton
class TraktVuEnvoi @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trakt: TraktRepository
) {
    private companion object {
        const val TAG = "TraktVu"
    }

    private val cleFile = stringPreferencesKey("file")
    private val gson = Gson()
    private val typeFile = object : TypeToken<List<TraktVuEnAttente>>() {}.type

    // Un seul passage à la fois sur la file : deux marquages rapprochés partent l'un après l'autre.
    private val verrou = Mutex()

    // Hors de l'écran : un envoi commencé se termine même si l'écran qui l'a lancé se ferme.
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Après un « vu » marqué : met les envois dans la file et la traite tout de suite. */
    fun envoyer(resultat: TraktVu.Resultat) {
        // Chaque arrêt laisse une ligne au journal (05/12/2026) : avant, un « vu » pouvait s'arrêter sans trace.
        Log.w(TAG, TraktVu.resume(resultat))
        if (resultat.envois.isEmpty() && resultat.sansNumero == 0) {
            Log.w(TAG, "Trakt : rien à envoyer pour ce « vu »")
            return
        }
        portee.launch {
            try {
                if (!trakt.estConnecte()) {
                    Log.w(TAG, "Trakt : aucun compte Trakt relié sur cet appareil, « vu » gardé dans BesoPlayer seulement")
                    return@launch
                }
                if (resultat.sansNumero > 0) {
                    Log.w(TAG, "Trakt : ${resultat.sansNumero} épisode(s) sans numéro lisible, non envoyé(s)")
                    trakt.annoncer(TraktVu.messageSansNumero(resultat.sansNumero))
                }
                if (resultat.envois.isEmpty()) return@launch
                verrou.withLock {
                    ecrire(TraktVu.fusionner(lire(), resultat.envois))
                    traiter(annoncer = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Trakt : envoi du « vu » interrompu (${e.javaClass.simpleName})")
            }
        }
    }

    /** À l'ouverture de l'appli : renvoie ce qui attend encore, sans message à l'écran (le journal le note). */
    fun reprendre() {
        portee.launch {
            try {
                // Une ligne par ouverture : dit si l'appli voit un compte Trakt relié, sans toucher à l'écran.
                val relie = trakt.estConnecte()
                Log.w(TAG, "Trakt : ouverture, compte relié sur cet appareil : ${if (relie) "oui" else "non"}, ${lire().size} envoi(s) en attente")
                if (!relie) return@launch
                verrou.withLock { traiter(annoncer = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Trakt : reprise de la file interrompue (${e.javaClass.simpleName})")
            }
        }
    }

    private suspend fun lire(): List<TraktVuEnAttente> = try {
        val json = context.traktVuDataStore.data.first()[cleFile]
        if (json.isNullOrBlank()) emptyList()
        else {
            val brut = gson.fromJson<List<TraktVuEnAttente>>(json, typeFile).orEmpty()
            val bons = brut.filter(::lisible)
            if (bons.size < brut.size) Log.w(TAG, "Trakt : ${brut.size - bons.size} envoi(s) illisible(s) écarté(s) de la file")
            bons
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Trakt : file d'attente illisible, remise à zéro (${e.javaClass.simpleName})")
        emptyList()
    }

    // Gson ne respecte pas les champs obligatoires de Kotlin : une ligne abîmée est écartée plutôt que de planter.
    @Suppress("SENSELESS_COMPARISON")
    private fun lisible(e: TraktVuEnAttente?): Boolean =
        e != null && e.type != null && e.titre != null && e.vuLe != null && (e.type == TraktVu.FILM || e.type == TraktVu.SERIE)

    private suspend fun ecrire(file: List<TraktVuEnAttente>) {
        context.traktVuDataStore.edit { p ->
            if (file.isEmpty()) p.remove(cleFile) else p[cleFile] = gson.toJson(file, typeFile)
        }
    }

    /** Traite la file dans l'ordre (sous le verrou). Au premier « injoignable », le reste attend tel quel. */
    private suspend fun traiter(annoncer: Boolean) {
        val file = lire()
        if (file.isEmpty()) {
            // Normal à l'ouverture ; juste après un « vu », la file relue vide veut dire que l'envoi s'est perdu.
            if (annoncer) Log.w(TAG, "Trakt : file d'attente vide à la relecture, rien envoyé")
            return
        }
        Log.w(TAG, "Trakt : ${file.size} envoi(s) à traiter")
        val maintenant = System.currentTimeMillis()
        val restants = ArrayList<TraktVuEnAttente>()
        var injoignable = false
        var premier = true
        for (envoi in file) {
            if (injoignable) {
                restants += envoi
                continue
            }
            if (!TraktVu.garder(envoi, maintenant)) {
                Log.w(TAG, "Trakt : « ${envoi.titre} » abandonné après ${envoi.essais} essais")
                continue
            }
            if (!premier) delay(TraktVu.PAUSE_ENTRE_ENVOIS_MS)
            premier = false
            if (envoyerUn(envoi, annoncer) == TraktVu.Issue.A_REESSAYER) {
                restants += envoi.copy(essais = envoi.essais + 1)
                injoignable = true
            }
        }
        ecrire(restants)
        if (injoignable) {
            Log.w(TAG, "Trakt : injoignable, ${restants.size} envoi(s) en attente")
            if (annoncer) trakt.annoncer(TraktVu.messagePlusTard())
        }
    }

    /** Un film ou une série : reconnaître, lire l'historique, envoyer le reste. */
    private suspend fun envoyerUn(envoi: TraktVuEnAttente, annoncer: Boolean): TraktVu.Issue {
        val ids = try {
            trakt.trouverPourHistorique(envoi.type, envoi.titre, envoi.annee, envoi.tmdb, envoi.imdb)
        } catch (e: TraktRepository.RechercheImpossible) {
            return TraktVu.Issue.A_REESSAYER
        }
        val traktId = ids?.trakt
        if (traktId == null) {
            Log.w(TAG, "Trakt : « ${envoi.titre} » introuvable, rien envoyé")
            if (annoncer) trakt.annoncer(TraktVu.messageIntrouvable(envoi))
            return TraktVu.Issue.ABANDON
        }

        // Ce que l'historique a déjà : Trakt accepte les doublons, c'est à nous de ne pas en envoyer.
        val reste: TraktVuEnAttente
        if (envoi.type == TraktVu.FILM) {
            val historique = trakt.historiqueFilm(traktId)
            when (val issue = TraktVu.issue(historique?.code())) {
                TraktVu.Issue.REUSSI -> if (!historique?.body().isNullOrEmpty()) {
                    Log.w(TAG, "Trakt : « ${envoi.titre} » déjà dans l'historique")
                    if (annoncer) trakt.annoncer(TraktVu.messageDejaLa(envoi))
                    return TraktVu.Issue.REUSSI
                }
                else -> return refus(envoi, issue, historique?.code(), annoncer)
            }
            reste = envoi
        } else {
            val avancement = trakt.avancementSerie(traktId)
            val issue = TraktVu.issue(avancement?.code())
            if (issue != TraktVu.Issue.REUSSI) return refus(envoi, issue, avancement?.code(), annoncer)
            reste = TraktVu.aEnvoyer(envoi, TraktVu.dejaVus(avancement?.body())) ?: run {
                Log.w(TAG, "Trakt : les ${envoi.episodes.orEmpty().size} épisodes de « ${envoi.titre} » sont déjà dans l'historique")
                if (annoncer) trakt.annoncer(TraktVu.messageDejaLa(envoi))
                return TraktVu.Issue.REUSSI
            }
        }

        val reponse = trakt.ajouterHistorique(TraktVu.demande(reste, traktId))
        val issue = TraktVu.issue(reponse?.code())
        if (issue != TraktVu.Issue.REUSSI) return refus(envoi, issue, reponse?.code(), annoncer)
        val corps = reponse?.body()
        val film = envoi.type == TraktVu.FILM
        val ajoutes = (if (film) corps?.added?.movies else corps?.added?.episodes) ?: 0
        val inconnus = corps?.notFound?.let { n ->
            if (film) n.movies.orEmpty().size else n.episodes.orEmpty().size + n.seasons.orEmpty().size
        } ?: 0
        val dejaLa = envoi.episodes.orEmpty().size - reste.episodes.orEmpty().size
        Log.w(TAG, "Trakt : « ${envoi.titre} » : $ajoutes ajouté(s), $dejaLa déjà là, $inconnus inconnu(s)")
        if (annoncer) {
            trakt.annoncer(
                if (ajoutes == 0 && inconnus > 0) TraktVu.messageIntrouvable(envoi)
                else TraktVu.messageAjout(envoi, ajoutes, dejaLa, inconnus)
            )
        }
        return TraktVu.Issue.REUSSI
    }

    /** Lecture ou envoi qui n'a pas abouti : à réessayer, ou abandonné avec un message. */
    private fun refus(envoi: TraktVuEnAttente, issue: TraktVu.Issue, code: Int?, annoncer: Boolean): TraktVu.Issue {
        if (issue == TraktVu.Issue.ABANDON) {
            Log.w(TAG, "Trakt : « ${envoi.titre} » refusé (HTTP $code)")
            if (annoncer) trakt.annoncer(TraktVu.messageRefus(envoi, code))
        }
        return issue
    }
}
