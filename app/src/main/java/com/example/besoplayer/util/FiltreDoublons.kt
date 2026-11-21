package com.example.besoplayer.util

/**
 * Écarte un même ordre reçu plusieurs fois en peu de temps.
 *
 * Sur la TV, un ordre « lire » envoyé par le téléphone (BesoLink) arrive par deux chemins :
 * PlaybackService (qui ramène l'appli au premier plan) et l'écoute directe du PlayerViewModel.
 * Sans filtre, la lecture démarrait deux fois et ouvrait deux connexions chez le fournisseur
 * (mesuré le 20/11/2026 : la première coupée au bout de 0,13 s), ce que refusent les
 * abonnements limités à une connexion.
 *
 * L'instant est passé en paramètre (SystemClock.elapsedRealtime() dans l'appli) pour les tests.
 */
class FiltreDoublons(private val delaiMs: Long) {

    private var derniereCle: Any? = null
    private var dernierInstantMs: Long = 0L
    private var aDejaVu = false

    /**
     * Rend vrai si [cle] est la même que celle du dernier ordre accepté, reçue moins de [delaiMs]
     * après lui. Un ordre accepté devient la nouvelle référence ; un doublon ne la déplace pas.
     */
    @Synchronized
    fun estDoublon(cle: Any, instantMs: Long): Boolean {
        val ecart = instantMs - dernierInstantMs
        val doublon = aDejaVu && cle == derniereCle && ecart in 0 until delaiMs
        if (!doublon) {
            derniereCle = cle
            dernierInstantMs = instantMs
            aDejaVu = true
        }
        return doublon
    }
}
