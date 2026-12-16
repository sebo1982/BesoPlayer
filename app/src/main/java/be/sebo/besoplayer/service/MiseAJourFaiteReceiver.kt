package be.sebo.besoplayer.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import be.sebo.besoplayer.BuildConfig
import be.sebo.besoplayer.R

/**
 * BesoPlayer vient d'être remplacé par sa nouvelle version (16/12/2026, util/MiseAJour). Seulement après « Mettre à
 * jour » (MiseAJourManager.installer note « numéro|heure » juste avant), il y a moins de [DELAI_MS] : rien pour une
 * installation à la main, par un ordinateur ou par l'ancienne mise à jour automatique.
 *
 * Android 9 et avant (télé Bravia) : BesoPlayer se rouvre tout seul. Android 10 et plus : une appli ne peut plus se
 * rouvrir seule (developer.android.com/guide/components/activities/background-starts, lu le 16/12/2026), sauf par une
 * notification touchée : « BesoPlayer est à jour · Touchez pour l'ouvrir ». Elle s'efface quand BesoPlayer revient à
 * l'écran (MiseAJourManager.noterVisibilite).
 *
 * Android 17 (émulateur, constaté le 16/12/2026 à 22:38) rouvre lui-même l'appli mise à jour pendant qu'elle était à
 * l'écran (l'interface système relance sa tâche) : si BesoPlayer est déjà revenu ([appliVisible]), pas de notification.
 *
 * Non exporté : MY_PACKAGE_REPLACED n'est envoyé que par Android lui-même, à l'appli remplacée.
 */
class MiseAJourFaiteReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = context.getSharedPreferences(MiseAJourManager.FICHIER_REGLAGES, Context.MODE_PRIVATE)
        val relance = prefs.getString(MiseAJourManager.CLE_RELANCE, null) ?: return
        prefs.edit().remove(MiseAJourManager.CLE_RELANCE).apply()
        val morceaux = relance.split('|')
        // Le numéro de la version qui tourne vraiment (ce code est celui de la nouvelle version), pas celui noté avant
        // l'installation : essai du 16/12 à 22:44, « 1.2.0 » annoncé alors que la 1.2.1 venait d'arriver par un ordinateur
        val numero = BuildConfig.VERSION_NAME
        val quand = morceaux.getOrNull(1)?.toLongOrNull() ?: return
        val ecart = System.currentTimeMillis() - quand
        if (ecart < 0 || ecart > DELAI_MS) {
            Log.w(TAG, "Version $numero installée, mais demandée il y a trop longtemps : rien")
            return
        }
        if (appliVisible) {
            Log.w(TAG, "Version $numero installée : BesoPlayer déjà rouvert par Android")
            return
        }
        // L'écran de lancement de BesoPlayer, celui de l'accueil de la télé d'abord (Android TV), sinon du téléphone
        val pm = context.packageManager
        val ouvrir = (pm.getLeanbackLaunchIntentForPackage(context.packageName)
            ?: pm.getLaunchIntentForPackage(context.packageName))
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (ouvrir == null) {
            Log.w(TAG, "Version $numero installée : écran de lancement introuvable")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            try {
                context.startActivity(ouvrir)
                Log.w(TAG, "Version $numero installée : BesoPlayer rouvert")
                return
            } catch (e: Exception) {
                Log.w(TAG, "Réouverture impossible : ${e.message}")
            }
        }
        notifier(context, numero, ouvrir)
    }

    private fun notifier(context: Context, numero: String, ouvrir: Intent) {
        try {
            val permise = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            val gestion = NotificationManagerCompat.from(context)
            if (!permise || !gestion.areNotificationsEnabled()) {
                Log.w(TAG, "Version $numero installée : notifications coupées, BesoPlayer à rouvrir à la main")
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val canal = NotificationChannel(CANAL, "Mises à jour", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Une nouvelle version de BesoPlayer vient de s'installer"
                }
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(canal)
            }
            val attente = PendingIntent.getActivity(
                context, 0, ouvrir, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CANAL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("BesoPlayer est à jour")
                .setContentText(
                    if (numero.isNotEmpty()) "Version $numero installée · Touchez pour l'ouvrir" else "Touchez pour l'ouvrir"
                )
                .setContentIntent(attente)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .build()
            gestion.notify(ID_NOTIFICATION, notification)
            Log.w(TAG, "Version $numero installée : notification « BesoPlayer est à jour » posée")
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification refusée : ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "Notification impossible : ${e.message}")
        }
    }

    companion object {
        private const val TAG = "MiseAJour"
        private const val CANAL = "mises_a_jour"
        const val ID_NOTIFICATION = 4127
        /** Au-delà, l'installation n'est plus celle de « Mettre à jour » (confirmation laissée en plan, par exemple). */
        private const val DELAI_MS = 30L * 60 * 1000
        /** BesoPlayer est à l'écran (tenu par MiseAJourManager.noterVisibilite, même processus). */
        @Volatile var appliVisible = false
    }
}
