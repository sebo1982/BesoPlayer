@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package be.sebo.besoplayer.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.IOException
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

/**
 * Langage sécurisé entre deux appareils BesoPlayer (BesoLink, 24/11/2026).
 *
 * Avant : la télé obéissait en clair à n'importe quel appareil du réseau (touches, texte, lecture d'une adresse au
 * choix) et importait d'office une sauvegarde reçue. Maintenant, chaque connexion se déroule ainsi :
 *  1. L'appareil qui reçoit (le « serveur », d'habitude la télé) écrit d'abord : « BESOLINK2 <son id> <défi> <son nom> ».
 *     Le défi est tiré au hasard à chaque connexion : un message enregistré puis renvoyé ne passe jamais.
 *  2. L'autre répond soit « MSG <son id> <message chiffré> » (déjà appairé), soit « PAIR <son id> <son nom> ».
 *  3. MSG : AES-256-GCM avec la clé du couple ; le défi et les deux identités sont authentifiés avec le message.
 *     Réponse : OK, INCONNU (pas ou plus appairé, ou message illisible), INTERDIT (ordre hors de son rôle),
 *     ECRAN (sauvegarde reçue alors que l'appli n'est pas à l'écran).
 *  4. PAIR : le serveur affiche un code à 6 chiffres (2 minutes) et répond « CODE » ; puis échange SRP-6a
 *     (SRP_A, SRP_B, SRP_M1, SRP_M2, voir [Srp6a]). Un seul essai par code ; 3 échecs en 10 minutes bloquent
 *     les demandes 5 minutes.
 * Une ancienne version de BesoPlayer n'écrit ni ne lit cet accueil : ses ordres sont refusés.
 */
object ProtocoleBesoLink {
    const val ENTETE = "BESOLINK2"

    /** Durée de validité d'un code affiché. */
    const val DUREE_CODE_MS = 120_000L

    /** Ordres d'un appareil qui me pilote (téléphone vers télé). */
    val ORDRES = setOf("PLAY", "BACKUP", "REMOTE", "TEXT", "SEEK", "GET_STATE")

    /** Retours d'un appareil que je pilote (télé vers téléphone). */
    val RETOURS = setOf("STATE", "KEYBOARD")

    private val hasard = SecureRandom()

    fun motCle(ligne: String): String = ligne.trimStart().substringBefore(' ').trim()

    /** Un appareil ne peut envoyer que ce que son rôle permet. */
    fun autorise(ligne: String, a: Appairage): Boolean = when (motCle(ligne)) {
        in ORDRES -> a.ilMePilote
        in RETOURS -> a.jeLePilote
        else -> false
    }

    fun aleatoire(octets: Int): ByteArray = ByteArray(octets).also { hasard.nextBytes(it) }

    fun nouvelId(): String = Hexa.texte(aleatoire(16))

    fun idValide(id: String): Boolean = id.length == 32 && id.all { it in '0'..'9' || it in 'a'..'f' }

    /** Code à 6 chiffres, zéros en tête compris (000000 à 999999). */
    fun nouveauCode(): String = hasard.nextInt(1_000_000).toString().padStart(6, '0')

    fun codeValide(code: String): Boolean = code.length == 6 && code.all { it in '0'..'9' }

    /** Texte libre (un nom) mis sur une ligne sans espace. */
    fun versLigne(texte: String): String = Base64.Default.encode(texte.toByteArray(Charsets.UTF_8))

    fun deLigne(b64: String): String? = try {
        String(Base64.Default.decode(b64), Charsets.UTF_8)
    } catch (e: IllegalArgumentException) {
        null
    }

    data class Accueil(val idServeur: String, val defi: String, val nomServeur: String)

    fun ligneAccueil(idServeur: String, defi: String, nom: String) = "$ENTETE $idServeur $defi ${versLigne(nom)}"

    fun lireAccueil(ligne: String?): Accueil? {
        val p = ligne?.trim()?.split(' ') ?: return null
        if (p.size != 4 || p[0] != ENTETE || !idValide(p[1]) || p[2].isEmpty()) return null
        return Accueil(p[1], p[2], deLigne(p[3])?.ifBlank { null } ?: "Appareil")
    }

    /** Données authentifiées avec chaque message : le message ne vaut que pour ce couple et cette connexion. */
    fun aad(idServeur: String, idClient: String, defi: String): ByteArray =
        "$ENTETE|$idServeur|$idClient|$defi".toByteArray(Charsets.UTF_8)

    fun identiteSrp(idClient: String, idServeur: String) = "$idClient|$idServeur"

    /** Clé du couple, tirée de la clé de l'échange SRP. */
    fun cleCouple(cleSrp: ByteArray): ByteArray = Srp6a.h("BesoLink/cle-couple".toByteArray(Charsets.UTF_8), cleSrp)

    /** Chiffre et signe : base64(vecteur de 12 octets | texte chiffré | étiquette de 16 octets). */
    fun sceller(cle: ByteArray, aad: ByteArray, texte: String): String {
        val iv = aleatoire(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cle, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad)
        return Base64.Default.encode(iv + c.doFinal(texte.toByteArray(Charsets.UTF_8)))
    }

    /** Ouvre un message scellé ; null s'il a été modifié, rejoué sur une autre connexion ou scellé avec une autre clé. */
    fun ouvrir(cle: ByteArray, aad: ByteArray, scelle: String): String? = try {
        val tout = Base64.Default.decode(scelle)
        if (tout.size < 12 + 16) {
            null
        } else {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(cle, "AES"), GCMParameterSpec(128, tout, 0, 12))
            c.updateAAD(aad)
            String(c.doFinal(tout, 12, tout.size - 12), Charsets.UTF_8)
        }
    } catch (e: Exception) {
        null
    }

    internal fun ecrire(sortie: OutputStream, ligne: String) {
        sortie.write((ligne + "\n").toByteArray(Charsets.UTF_8))
        sortie.flush()
    }

    internal fun ecrireSansErreur(sortie: OutputStream, ligne: String) {
        try { ecrire(sortie, ligne) } catch (e: Exception) { /* l'autre est déjà parti */ }
    }

    /** Message à montrer sur l'appareil qui tape le code, d'après la réponse de l'autre. */
    fun messageRefus(ligne: String?, nom: String): String = when (ligne?.trim()) {
        null -> "La demande a été refusée ou a expiré sur « $nom »."
        "REFUS ecran" -> "Ouvrez BesoPlayer sur « $nom », puis réessayez."
        "REFUS occupe" -> "« $nom » affiche déjà une autre demande. Réessayez dans un instant."
        "REFUS attente" -> "Trop d'essais : réessayez dans quelques minutes."
        "REFUS code" -> "Code incorrect. Recommencez pour obtenir un nouveau code."
        "REFUS delai" -> "Le code a expiré. Recommencez."
        "REFUS refuse" -> "La demande a été refusée sur « $nom »."
        else -> "Échange interrompu avec « $nom »."
    }
}

/**
 * Côté appareil qui reçoit (la télé, ou un téléphone qui reçoit une sauvegarde). Une connexion = un appel à [traiter],
 * sur un fil d'arrière-plan (lectures bloquantes).
 */
class ServeurBesoLink(
    private val registre: Appairages,
    private val nomLocal: () -> String,
    private val horloge: () -> Long = System::currentTimeMillis,
    private val genererCode: () -> String = ProtocoleBesoLink::nouveauCode
) {
    /** Ce que l'écran de l'appareil sait faire pour l'appairage. */
    interface Ecran {
        /** L'appli est-elle à l'écran (sinon personne ne verrait le code) ? */
        fun peutAfficher(): Boolean

        /** Ordre accepté maintenant ? (une sauvegarde demande l'appli à l'écran, pour confirmer l'import) */
        fun peutRecevoir(motCle: String): Boolean = true

        /** Montre le code ; [refuser] interrompt la demande. Faux si une autre demande est déjà affichée. */
        fun montrerCode(idClient: String, nomClient: String, code: String, expireA: Long, refuser: () -> Unit): Boolean

        /** Fin de la demande, réussie ou non, avec le message à montrer. */
        fun terminer(nomClient: String, reussi: Boolean, message: String)
    }

    sealed class Issue {
        data class Message(val ligne: String, val appareil: Appairage) : Issue()
        data class Appaire(val appareil: Appairage) : Issue()
        data class Refus(val raison: String) : Issue()
    }

    private val echecs = ArrayDeque<Long>()
    private var bloqueJusqua = 0L

    /**
     * Mène une connexion entrante. [fermer] coupe la connexion (refus depuis l'écran) ; [delaiLecture] règle le
     * délai maximal de la prochaine lecture (l'attente du code dure jusqu'à 2 minutes).
     */
    fun traiter(
        entree: BufferedReader,
        sortie: OutputStream,
        ecran: Ecran,
        fermer: () -> Unit,
        delaiLecture: (Int) -> Unit
    ): Issue {
        val idLocal = registre.idLocal()
        val defi = ProtocoleBesoLink.versLigne(Hexa.texte(ProtocoleBesoLink.aleatoire(16)))
        ProtocoleBesoLink.ecrire(sortie, ProtocoleBesoLink.ligneAccueil(idLocal, defi, nomLocal()))
        val ligne = entree.readLine() ?: return Issue.Refus("connexion fermée sans message")
        val p = ligne.trim().split(' ')
        return when (p[0]) {
            "MSG" -> recevoirMessage(p, idLocal, defi, sortie, ecran)
            "PAIR" -> appairer(p, idLocal, entree, sortie, ecran, fermer, delaiLecture)
            // Ancienne version de BesoPlayer, ou appareil qui n'est pas BesoPlayer : aucune réponse, rien n'est fait
            else -> Issue.Refus("message non sécurisé (ancienne version ?) : ${ProtocoleBesoLink.motCle(ligne).take(12)}")
        }
    }

    private fun recevoirMessage(p: List<String>, idLocal: String, defi: String, sortie: OutputStream, ecran: Ecran): Issue {
        if (p.size != 3 || !ProtocoleBesoLink.idValide(p[1])) {
            ProtocoleBesoLink.ecrire(sortie, "INCONNU")
            return Issue.Refus("message mal formé")
        }
        val a = registre.trouver(p[1])
        if (a == null) {
            ProtocoleBesoLink.ecrire(sortie, "INCONNU")
            return Issue.Refus("appareil non appairé")
        }
        val texte = ProtocoleBesoLink.ouvrir(a.cleOctets(), ProtocoleBesoLink.aad(idLocal, a.id, defi), p[2])
        if (texte == null) {
            ProtocoleBesoLink.ecrire(sortie, "INCONNU")
            return Issue.Refus("message illisible ou rejoué de « ${a.nom} »")
        }
        val motCle = ProtocoleBesoLink.motCle(texte)
        if (!ProtocoleBesoLink.autorise(texte, a)) {
            ProtocoleBesoLink.ecrire(sortie, "INTERDIT")
            return Issue.Refus("$motCle interdit pour « ${a.nom} »")
        }
        if (!ecran.peutRecevoir(motCle)) {
            ProtocoleBesoLink.ecrire(sortie, "ECRAN")
            return Issue.Refus("$motCle refusé : appli pas à l'écran")
        }
        ProtocoleBesoLink.ecrire(sortie, "OK")
        registre.noterVu(a.id, horloge())
        return Issue.Message(texte, a)
    }

    private fun appairer(
        p: List<String>,
        idLocal: String,
        entree: BufferedReader,
        sortie: OutputStream,
        ecran: Ecran,
        fermer: () -> Unit,
        delaiLecture: (Int) -> Unit
    ): Issue {
        if (p.size != 3 || !ProtocoleBesoLink.idValide(p[1]) || p[1] == idLocal) return Issue.Refus("demande mal formée")
        val idClient = p[1]
        val nomClient = ProtocoleBesoLink.deLigne(p[2])?.replace('\n', ' ')?.trim()?.take(60)?.ifBlank { null } ?: "Appareil"
        val debut = horloge()
        if (estBloque(debut)) {
            ProtocoleBesoLink.ecrire(sortie, "REFUS attente")
            return Issue.Refus("trop d'essais")
        }
        if (!ecran.peutAfficher()) {
            ProtocoleBesoLink.ecrire(sortie, "REFUS ecran")
            return Issue.Refus("appli pas à l'écran")
        }
        val code = genererCode()
        val expireA = debut + ProtocoleBesoLink.DUREE_CODE_MS
        val refuse = AtomicBoolean(false)
        val affiche = ecran.montrerCode(idClient, nomClient, code, expireA) {
            refuse.set(true)
            ProtocoleBesoLink.ecrireSansErreur(sortie, "REFUS refuse")
            fermer()
        }
        if (!affiche) {
            ProtocoleBesoLink.ecrire(sortie, "REFUS occupe")
            return Issue.Refus("autre demande en cours")
        }
        try {
            ProtocoleBesoLink.ecrire(sortie, "CODE")
            delaiLecture(ProtocoleBesoLink.DUREE_CODE_MS.toInt())
            val la = try {
                entree.readLine()?.trim()
            } catch (e: SocketTimeoutException) {
                ProtocoleBesoLink.ecrireSansErreur(sortie, "REFUS delai")
                return finir(ecran, nomClient, "Le code a expiré.", "code expiré")
            }
            if (la == null) {
                return finir(ecran, nomClient, if (refuse.get()) "Demande refusée." else "Demande annulée sur « $nomClient ».", "annulée")
            }
            if (horloge() > expireA) {
                ProtocoleBesoLink.ecrire(sortie, "REFUS delai")
                return finir(ecran, nomClient, "Le code a expiré.", "code expiré")
            }
            val pa = la.split(' ')
            val publicA = if (pa.size == 2 && pa[0] == "SRP_A") pa[1].toBigIntegerOrNull(16) else null
            val serveur = Srp6a.Serveur(ProtocoleBesoLink.identiteSrp(idClient, idLocal), code)
            if (publicA == null || !serveur.recevoirA(publicA)) {
                noterEchec(horloge())
                ProtocoleBesoLink.ecrire(sortie, "REFUS invalide")
                return finir(ecran, nomClient, "Échange invalide : « $nomClient » n'est pas appairé.", "échange invalide")
            }
            ProtocoleBesoLink.ecrire(sortie, "SRP_B ${Hexa.texte(serveur.sel)} ${serveur.publicB.toString(16)}")
            delaiLecture(15_000)
            val lm = entree.readLine()?.trim()
            val pm = lm?.split(' ')
            val m1 = if (pm != null && pm.size == 2 && pm[0] == "SRP_M1") Hexa.octetsOuNull(pm[1]) else null
            val m2 = m1?.let { serveur.verifierClient(it) }
            val cle = serveur.cle()
            if (m2 == null || cle == null) {
                noterEchec(horloge())
                if (lm != null) ProtocoleBesoLink.ecrire(sortie, "REFUS code")
                return finir(ecran, nomClient, "Code incorrect : « $nomClient » n'est pas appairé.", "code incorrect")
            }
            registre.enregistrer(idClient, nomClient, ProtocoleBesoLink.cleCouple(cle), ilMePilote = true, maintenant = horloge())
            ProtocoleBesoLink.ecrire(sortie, "SRP_M2 ${Hexa.texte(m2)}")
            ecran.terminer(nomClient, true, "« $nomClient » est appairé : il peut maintenant piloter cet appareil.")
            val appareil = registre.trouver(idClient) ?: return Issue.Refus("registre indisponible")
            return Issue.Appaire(appareil)
        } catch (e: IOException) {
            return finir(ecran, nomClient, if (refuse.get()) "Demande refusée." else "Demande annulée sur « $nomClient ».", "interrompue")
        }
    }

    private fun finir(ecran: Ecran, nomClient: String, message: String, raison: String): Issue {
        ecran.terminer(nomClient, false, message)
        return Issue.Refus(raison)
    }

    @Synchronized
    private fun estBloque(maintenant: Long): Boolean = maintenant < bloqueJusqua

    @Synchronized
    private fun noterEchec(maintenant: Long) {
        echecs.addLast(maintenant)
        while (echecs.isNotEmpty() && maintenant - echecs.first() > FENETRE_ECHECS_MS) echecs.removeFirst()
        if (echecs.size >= ECHECS_MAX) {
            bloqueJusqua = maintenant + BLOCAGE_MS
            echecs.clear()
        }
    }

    companion object {
        const val ECHECS_MAX = 3
        const val FENETRE_ECHECS_MS = 10 * 60_000L
        const val BLOCAGE_MS = 5 * 60_000L
    }
}

/** Côté appareil qui envoie (le téléphone, ou la télé quand elle renvoie son état). */
class ClientBesoLink(
    private val registre: Appairages,
    private val nomLocal: () -> String,
    private val horloge: () -> Long = System::currentTimeMillis
) {
    sealed class Envoi {
        object Ok : Envoi()
        /** Pas (ou plus) appairé avec cet appareil : il faut l'appairer. */
        data class NonAppaire(val idServeur: String, val nomServeur: String) : Envoi()
        /** Pas d'accueil sécurisé : l'autre appareil a une ancienne version de BesoPlayer. */
        object AncienneVersion : Envoi()
        data class Refuse(val reponse: String, val nomServeur: String) : Envoi()
    }

    sealed class ResultatAppairage {
        data class Reussi(val appareil: Appairage) : ResultatAppairage()
        data class Echec(val message: String) : ResultatAppairage()
        object Annule : ResultatAppairage()
    }

    private class Saisi(val code: String?)
    private class Lu(val ligne: String?)

    /** Envoie une ligne chiffrée à un appareil appairé. Lectures bloquantes : à appeler hors du fil principal. */
    fun envoyer(entree: BufferedReader, sortie: OutputStream, ligne: String): Envoi {
        val accueil = lireAccueilOuNull(entree) ?: return Envoi.AncienneVersion
        val a = registre.trouver(accueil.idServeur) ?: return Envoi.NonAppaire(accueil.idServeur, accueil.nomServeur)
        val idLocal = registre.idLocal()
        val scelle = ProtocoleBesoLink.sceller(a.cleOctets(), ProtocoleBesoLink.aad(accueil.idServeur, idLocal, accueil.defi), ligne.trimEnd('\n', '\r'))
        ProtocoleBesoLink.ecrire(sortie, "MSG $idLocal $scelle")
        return when (val r = entree.readLine()?.trim()) {
            "OK" -> {
                registre.noterVu(a.id, horloge())
                Envoi.Ok
            }
            // L'autre appareil m'a oublié (ou a été réinstallé) : il faut se réappairer
            "INCONNU" -> Envoi.NonAppaire(accueil.idServeur, accueil.nomServeur)
            else -> Envoi.Refuse(r ?: "sans réponse", accueil.nomServeur)
        }
    }

    /**
     * Appaire cet appareil avec le serveur : il affiche un code, [demanderCode] le fait taper (null = annulé).
     * Pendant l'attente, la connexion est écoutée : un refus ou l'expiration du code sur l'autre appareil met fin
     * à la saisie. [fermer] coupe la connexion (annulation) ; [delaiLecture] règle le délai maximal des lectures
     * (court pour l'accueil, 2 minutes et quelques pendant la saisie du code).
     */
    suspend fun appairer(
        entree: BufferedReader,
        sortie: OutputStream,
        fermer: () -> Unit,
        delaiLecture: (Int) -> Unit,
        demanderCode: suspend (idServeur: String, nomServeur: String) -> String?
    ): ResultatAppairage = coroutineScope { derouler(this, entree, sortie, fermer, delaiLecture, demanderCode) }

    private suspend fun derouler(
        portee: CoroutineScope,
        entree: BufferedReader,
        sortie: OutputStream,
        fermer: () -> Unit,
        delaiLecture: (Int) -> Unit,
        demanderCode: suspend (idServeur: String, nomServeur: String) -> String?
    ): ResultatAppairage {
        val accueil = withContext(Dispatchers.IO) { lireAccueilOuNull(entree) }
            ?: return ResultatAppairage.Echec("Cet appareil a une ancienne version de BesoPlayer : mettez-le à jour.")
        val nom = accueil.nomServeur
        val idLocal = registre.idLocal()
        val premiere = withContext(Dispatchers.IO) {
            ProtocoleBesoLink.ecrire(sortie, "PAIR $idLocal ${ProtocoleBesoLink.versLigne(nomLocal())}")
            entree.readLine()?.trim()
        }
        if (premiere != "CODE") return ResultatAppairage.Echec(ProtocoleBesoLink.messageRefus(premiere, nom))

        // Écoute de la connexion pendant la saisie : la prochaine ligne est un refus, ou la réponse au code.
        // Le serveur répond au plus tard à l'expiration du code (« REFUS delai »).
        delaiLecture((ProtocoleBesoLink.DUREE_CODE_MS + 20_000L).toInt())
        val lecture = portee.async(Dispatchers.IO) {
            try { entree.readLine()?.trim() } catch (e: IOException) { null }
        }
        val saisie = portee.async { demanderCode(accueil.idServeur, nom) }
        val premier = select<Any> {
            saisie.onAwait { Saisi(it) }
            lecture.onAwait { Lu(it) }
        }
        if (premier is Lu) {
            saisie.cancel()
            return ResultatAppairage.Echec(ProtocoleBesoLink.messageRefus(premier.ligne, nom))
        }
        val code = (premier as Saisi).code
        if (code == null || !ProtocoleBesoLink.codeValide(code)) {
            fermer()
            lecture.await()
            return ResultatAppairage.Annule
        }

        val client = Srp6a.Client(ProtocoleBesoLink.identiteSrp(idLocal, accueil.idServeur))
        withContext(Dispatchers.IO) { ProtocoleBesoLink.ecrire(sortie, "SRP_A ${client.publicA.toString(16)}") }
        val lb = lecture.await()
        val pb = lb?.split(' ')
        val sel = if (pb != null && pb.size == 3 && pb[0] == "SRP_B") Hexa.octetsOuNull(pb[1]) else null
        val publicB = if (sel != null) pb!![2].toBigIntegerOrNull(16) else null
        if (sel == null || publicB == null) return ResultatAppairage.Echec(ProtocoleBesoLink.messageRefus(lb, nom))
        val m1 = client.preuve(code, sel, publicB)
            ?: return ResultatAppairage.Echec("Réponse invalide de « $nom » : appairage annulé.")

        delaiLecture(15_000)
        val lm = withContext(Dispatchers.IO) {
            ProtocoleBesoLink.ecrire(sortie, "SRP_M1 ${Hexa.texte(m1)}")
            entree.readLine()?.trim()
        }
        val pm = lm?.split(' ')
        val m2 = (if (pm != null && pm.size == 2 && pm[0] == "SRP_M2") Hexa.octetsOuNull(pm[1]) else null)
            ?: return ResultatAppairage.Echec(ProtocoleBesoLink.messageRefus(lm, nom))
        if (!client.verifierServeur(m2)) {
            return ResultatAppairage.Echec("« $nom » n'a pas prouvé qu'il connaissait le code : appairage annulé.")
        }
        val cle = client.cle() ?: return ResultatAppairage.Echec("Appairage annulé.")
        registre.enregistrer(accueil.idServeur, nom, ProtocoleBesoLink.cleCouple(cle), ilMePilote = false, maintenant = horloge())
        val appareil = registre.trouver(accueil.idServeur) ?: return ResultatAppairage.Echec("Appairage non enregistré.")
        return ResultatAppairage.Reussi(appareil)
    }

    private fun lireAccueilOuNull(entree: BufferedReader): ProtocoleBesoLink.Accueil? = try {
        ProtocoleBesoLink.lireAccueil(entree.readLine())
    } catch (e: SocketTimeoutException) {
        null
    }
}
