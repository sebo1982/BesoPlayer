package com.example.besoplayer.util

import java.util.concurrent.ConcurrentHashMap

/**
 * Mémoire des adresses de serveurs trouvées par la recherche chiffrée (DnsManager, Cloudflare par exemple).
 *
 * Mesure du 21/11/2026 sur la Bravia : à chaque ouverture d'une vidéo (démarrage, saut), BesoPlayer redemandait
 * l'adresse du serveur à Cloudflare, nouvelle connexion chiffrée comprise. La brique DnsOverHttps d'OkHttp 4.12.0
 * ne garde rien sans cache HTTP, et Cloudflare n'envoie aucune durée de validité (pas de Cache-Control) : un cache
 * HTTP ne garderait donc rien non plus. D'où cette petite mémoire.
 *
 * - Une adresse est réutilisée pendant [fraicheurMs] (5 min, la durée de réserve des connexions du lecteur).
 * - Si la recherche échoue, une adresse plus ancienne mais connue depuis moins de [secoursMs] (1 h) sert de
 *   secours, avant le repli sur la recherche du système (souvent filtrée par l'opérateur).
 * Utilisable depuis plusieurs fils à la fois.
 */
class MemoireAdresses<T>(
    private val fraicheurMs: Long = 5 * 60_000L,
    private val secoursMs: Long = 60 * 60_000L,
    private val capacite: Int = 256,
    private val horloge: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private class Entree<T>(val adresses: List<T>, val instant: Long)

    private val entrees = ConcurrentHashMap<String, Entree<T>>()

    /** Adresses de [nom] : celles en mémoire si elles sont fraîches, sinon [source], avec secours en cas d'échec. */
    fun chercher(nom: String, source: (String) -> List<T>): List<T> {
        val maintenant = horloge()
        val connue = entrees[nom]
        if (connue != null && maintenant - connue.instant < fraicheurMs) return connue.adresses
        val neuves = try {
            source(nom)
        } catch (e: Exception) {
            if (connue != null && maintenant - connue.instant < secoursMs) return connue.adresses
            throw e
        }
        if (neuves.isNotEmpty()) {
            if (entrees.size >= capacite) faireLeMenage(maintenant)
            entrees[nom] = Entree(neuves, maintenant)
        }
        return neuves
    }

    /** Oublie tout (changement de service de recherche). */
    fun vider() = entrees.clear()

    private fun faireLeMenage(maintenant: Long) {
        entrees.entries.removeAll { maintenant - it.value.instant >= secoursMs }
        if (entrees.size >= capacite) entrees.clear()
    }
}
