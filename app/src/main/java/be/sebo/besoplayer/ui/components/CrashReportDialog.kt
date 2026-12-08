package be.sebo.besoplayer.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * Proposé au démarrage qui suit un plantage : le rapport reste sur l'appareil,
 * l'utilisateur le copie ou le partage lui-même.
 */
@Composable
fun CrashReportDialog(report: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("BesoPlayer s'est fermé la dernière fois") },
        text = {
            Column {
                Text(
                    "Le rapport ci-dessous est resté sur cet appareil, rien n'a été envoyé. " +
                        "Copiez-le ou partagez-le pour qu'on trouve la cause. " +
                        "Les identifiants de vos fournisseurs y sont masqués."
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Pour ne plus voir cette fenêtre : Réglages > Options avancées > Rapport de plantage.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                Box(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        report,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        },
        // Télé : boutons lisibles sous le curseur, curseur sur « Fermer » (08/12/2026, BoutonFenetre)
        confirmButton = {
            BoutonFenetre("Copier le rapport", onClick = { copierRapport(context, report) })
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BoutonFenetre("Partager", onClick = { partagerRapport(context, report) })
                BoutonFenetre("Fermer", onClick = onDismiss, focusInitial = true)
            }
        }
    )
}

private fun copierRapport(context: Context, report: String) {
    try {
        val presse = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        presse.setPrimaryClip(ClipData.newPlainText("Rapport BesoPlayer", report))
        // Android 13 et plus affiche déjà sa propre confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, "Rapport copié", Toast.LENGTH_SHORT).show()
        }
    } catch (e: Exception) {
        Toast.makeText(context, "Copie impossible sur cet appareil", Toast.LENGTH_SHORT).show()
    }
}

private fun partagerRapport(context: Context, report: String) {
    try {
        val envoi = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Rapport de plantage BesoPlayer")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        val choix = Intent.createChooser(envoi, "Partager le rapport").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(choix)
    } catch (e: Exception) {
        Toast.makeText(context, "Aucune application de partage sur cet appareil", Toast.LENGTH_SHORT).show()
    }
}
