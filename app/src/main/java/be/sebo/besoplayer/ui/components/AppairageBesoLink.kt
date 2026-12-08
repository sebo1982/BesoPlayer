package be.sebo.besoplayer.ui.components

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.sebo.besoplayer.service.BesoLinkManager
import be.sebo.besoplayer.util.Appairage
import be.sebo.besoplayer.util.ProtocoleBesoLink
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Appairage BesoLink à l'écran (24/11/2026) : l'appareil qui reçoit affiche un code à 6 chiffres (et un code QR qui
 * le contient), l'autre le tape ou le scanne. Posé une fois au-dessus de toute l'appli (MainActivity), sur la télé
 * comme sur le téléphone : un téléphone peut aussi recevoir une sauvegarde d'un autre téléphone.
 */

private val FOND = Color(0xFF1A1A1A)

/** Les fenêtres d'appairage, au-dessus de tout l'écran. */
@Composable
fun AppairageBesoLink(besoLink: BesoLinkManager, isTv: Boolean) {
    val demande by besoLink.demandeAffichee.collectAsStateWithLifecycle()
    val saisie by besoLink.saisieAppairage.collectAsStateWithLifecycle()

    demande?.let { d ->
        CodeAffiche(d, onRefuser = besoLink::refuserDemande, onFermer = besoLink::fermerDemande)
    }
    // Une seule fenêtre à la fois : la demande affichée passe d'abord
    if (demande == null) {
        saisie?.let { s ->
            SaisieCode(
                s,
                isTv = isTv,
                onValider = besoLink::saisirCode,
                onAnnuler = besoLink::annulerSaisie,
                onFermer = besoLink::fermerSaisie
            )
        }
    }
}

/** Le code est affiché ici : l'autre appareil doit le taper. */
@Composable
private fun CodeAffiche(d: BesoLinkManager.DemandeAffichee, onRefuser: () -> Unit, onFermer: () -> Unit) {
    val enCours = d.resultat == null
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = { if (enCours) onRefuser() else onFermer() },
        containerColor = FOND,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(if (enCours) "Appairer « ${d.nomClient} » ?" else if (d.reussi == true) "Appareil appairé" else "Appairage non fait")
        },
        text = {
            if (enCours) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Tapez ce code sur « ${d.nomClient} », ou scannez le code QR avec lui :")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            d.code.chunked(3).joinToString(" "),
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,
                            color = Color.White
                        )
                        d.qr?.let { image ->
                            Spacer(Modifier.width(24.dp))
                            Box(
                                modifier = Modifier.size(140.dp).background(Color.White).padding(6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                // Fabriqué sur l'appareil (CodeQr) : bords nets, rien à charger
                                Image(
                                    bitmap = remember(image) { image.asImageBitmap() },
                                    contentDescription = "Code QR d'appairage",
                                    filterQuality = FilterQuality.None,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                    val restant by produceState(initialValue = secondesRestantes(d.expireA), d.expireA) {
                        while (value > 0) {
                            delay(1_000)
                            value = secondesRestantes(d.expireA)
                        }
                    }
                    Text(
                        "Valable encore ${restant / 60}:${(restant % 60).toString().padStart(2, '0')}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                    Text(
                        "Si ce n'est pas vous qui le demandez, refusez.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                }
            } else {
                Text((if (d.reussi == true) "✅ " else "⛔ ") + (d.resultat ?: ""))
            }
        },
        // Télé : bouton de choix blanc à texte noir sous le curseur (BoutonFenetre, 08/12/2026) ; avant, bouton texte
        // lavande dont le curseur ne se voyait presque pas. Téléphone : le bouton texte d'avant.
        confirmButton = {
            if (enCours) {
                BoutonFenetre(texte = "Refuser", onClick = onRefuser, modifier = Modifier.focusRequester(focus))
            } else {
                BoutonFenetre(texte = "OK", onClick = onFermer, modifier = Modifier.focusRequester(focus))
            }
        }
    )
    // Sur la télé, le curseur doit être dans la fenêtre (sinon OK irait à l'écran du dessous)
    LaunchedEffect(enCours) {
        delay(150)
        try { focus.requestFocus() } catch (_: Exception) {}
    }
}

private fun secondesRestantes(expireA: Long): Int =
    ((expireA - System.currentTimeMillis()) / 1_000L).coerceAtLeast(0L).toInt()

/** Le code s'affiche sur l'autre appareil : on le tape (ou on le scanne) ici. */
@Composable
private fun SaisieCode(
    s: BesoLinkManager.SaisieAppairage,
    isTv: Boolean,
    onValider: (String) -> Unit,
    onAnnuler: () -> Unit,
    onFermer: () -> Unit
) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    var code by remember(s) { mutableStateOf("") }
    var erreurScan by remember(s) { mutableStateOf<String?>(null) }
    val fini = s is BesoLinkManager.SaisieAppairage.Reussi || s is BesoLinkManager.SaisieAppairage.Echec

    AlertDialog(
        onDismissRequest = { if (fini) onFermer() else onAnnuler() },
        containerColor = FOND,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Appairer avec « ${s.nomServeur} »") },
        text = {
            when (s) {
                is BesoLinkManager.SaisieAppairage.Connexion -> Attente("Connexion à « ${s.nomServeur} »…")
                is BesoLinkManager.SaisieAppairage.Verification -> Attente("Vérification du code…")
                is BesoLinkManager.SaisieAppairage.Reussi -> Text("✅ « ${s.nomServeur} » est appairé : vous pouvez le piloter.")
                is BesoLinkManager.SaisieAppairage.Echec -> Text("⛔ ${s.message}")
                is BesoLinkManager.SaisieAppairage.Code -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Pour sécuriser la liaison, « ${s.nomServeur} » affiche maintenant un code à 6 chiffres. Tapez-le ici :")
                    OutlinedTextField(
                        value = code,
                        onValueChange = { v -> code = v.filter { it in '0'..'9' }.take(6) },
                        singleLine = true,
                        placeholder = { Text("000000", color = Color.Gray) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (ProtocoleBesoLink.codeValide(code)) onValider(code) }),
                        textStyle = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 6.sp, textAlign = TextAlign.Center),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus)
                    )
                    if (!isTv) {
                        TextButton(onClick = {
                            erreurScan = null
                            scannerCodeAppairage(context, s.idServeur, onCode = onValider, onErreur = { erreurScan = it })
                        }) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Scanner le code QR")
                        }
                    }
                    erreurScan?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = {
            when (s) {
                is BesoLinkManager.SaisieAppairage.Code ->
                    TextButton(onClick = { onValider(code) }, enabled = ProtocoleBesoLink.codeValide(code)) { Text("Valider") }
                is BesoLinkManager.SaisieAppairage.Reussi, is BesoLinkManager.SaisieAppairage.Echec ->
                    TextButton(onClick = onFermer, modifier = Modifier.focusRequester(focus)) { Text("OK") }
                else -> {}
            }
        },
        dismissButton = {
            if (!fini) TextButton(onClick = onAnnuler) { Text("Annuler") }
        }
    )
    LaunchedEffect(s::class) {
        if (s is BesoLinkManager.SaisieAppairage.Code || fini) {
            delay(150)
            try { focus.requestFocus() } catch (_: Exception) {}
        }
    }
    // Réussi : la fenêtre se ferme seule après un instant
    if (s is BesoLinkManager.SaisieAppairage.Reussi) {
        LaunchedEffect(s) {
            delay(2_500)
            onFermer()
        }
    }
}

@Composable
private fun Attente(texte: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(texte)
    }
}

/** Lit le code QR affiché par l'autre appareil (besolink://appairage?id=…&code=…). */
private fun scannerCodeAppairage(context: Context, idServeur: String, onCode: (String) -> Unit, onErreur: (String) -> Unit) {
    try {
        GmsBarcodeScanning.getClient(context).startScan()
            .addOnSuccessListener { lu ->
                val uri = try { Uri.parse(lu.rawValue.orEmpty()) } catch (e: Exception) { null }
                if (uri == null || uri.scheme != "besolink" || uri.host != "appairage") {
                    onErreur("Ce n'est pas le code QR d'appairage de BesoPlayer.")
                    return@addOnSuccessListener
                }
                val code = uri.getQueryParameter("code").orEmpty()
                when {
                    uri.getQueryParameter("id") != idServeur -> onErreur("Ce code QR vient d'un autre appareil.")
                    !ProtocoleBesoLink.codeValide(code) -> onErreur("Code QR illisible : tapez le code.")
                    else -> onCode(code)
                }
            }
            .addOnFailureListener { onErreur("Scan impossible : tapez le code.") }
    } catch (e: Exception) {
        onErreur("Scan impossible : tapez le code.")
    }
}

/** Sauvegarde reçue d'un appareil appairé : rien n'est importé sans accord (avant : importée d'office sur la télé). */
@Composable
fun SauvegardeRecue(de: String?, onImporter: () -> Unit, onRefuser: () -> Unit) {
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onRefuser,
        containerColor = FOND,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Sauvegarde reçue") },
        text = {
            Text(
                (de?.let { "« $it »" } ?: "Un appareil appairé") +
                    " vous envoie une sauvegarde (comptes, favoris, réglages). Voulez-vous l'importer ? " +
                    "Les réglages reçus remplaceront ceux de cet appareil."
            )
        },
        // Télé : boutons de choix blancs sous le curseur (BoutonFenetre, 08/12/2026) ; téléphone : comme avant
        confirmButton = {
            BoutonFenetre(texte = "Importer", onClick = onImporter, modifier = Modifier.focusRequester(focus))
        },
        dismissButton = {
            BoutonFenetre(texte = "Refuser", onClick = onRefuser)
        }
    )
    LaunchedEffect(Unit) {
        delay(150)
        try { focus.requestFocus() } catch (_: Exception) {}
    }
}

/** Réglages : les appareils appairés, avec « Oublier ». */
@Composable
fun AppareilsAppaires(besoLink: BesoLinkManager, isTv: Boolean) {
    val liste by besoLink.appairages.collectAsStateWithLifecycle()
    val format = remember { SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE) }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Appareils appairés",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp)
        )
        if (liste.isEmpty()) {
            Text(
                if (isTv) {
                    "Aucun appareil appairé. Quand un téléphone voudra piloter cette TV ou lui envoyer une sauvegarde, " +
                        "un code s'affichera ici : il suffira de le taper sur le téléphone."
                } else {
                    "Aucun appareil appairé. La première fois que vous envoyez une vidéo, une touche ou une sauvegarde " +
                        "à une TV, elle affiche un code à taper ici. Ensuite, la liaison est chiffrée."
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }
        liste.forEach { a ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(a.nom, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        role(a) + " · depuis le " + format.format(Date(a.depuis)),
                        color = Color.Gray,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                ScaledOutlinedButton(onClick = { besoLink.oublierAppairage(a.id) }) { Text("Oublier") }
            }
        }
    }
}

private fun role(a: Appairage): String = when {
    a.ilMePilote && a.jeLePilote -> "Liaison dans les deux sens"
    a.ilMePilote -> "Pilote cet appareil"
    else -> "Piloté par cet appareil"
}
