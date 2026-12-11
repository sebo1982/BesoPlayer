package be.sebo.besoplayer.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.EntryPointAccessors

/**
 * Réponse d'Android à une installation de mise à jour (11/12/2026, service/MiseAJourManager) : réussite, refus,
 * ou « confirmation nécessaire » avec l'écran à montrer. Non exporté : seul Android, par l'intention en attente
 * remise à la session d'installation, peut l'appeler.
 */
class MiseAJourReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESULTAT) return
        val acces = EntryPointAccessors.fromApplication(context.applicationContext, MiseAJourManager.Acces::class.java)
        acces.miseAJour().surResultat(intent)
    }

    companion object {
        const val ACTION_RESULTAT = "be.sebo.besoplayer.action.RESULTAT_MISE_A_JOUR"
        const val EXTRA_NUMERO = "numero"
    }
}
