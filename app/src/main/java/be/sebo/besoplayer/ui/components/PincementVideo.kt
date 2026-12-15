package be.sebo.besoplayer.ui.components

import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.media3.ui.PlayerView
import be.sebo.besoplayer.util.ZoomVideo
import kotlin.math.roundToInt

/**
 * Le pincement sur la vidéo du téléphone (sebo1982, 15/12/2026 ; calculs dans util/ZoomVideo).
 *
 * À poser AVANT les autres gestes de la vidéo : il voit chaque toucher en premier (passe Initial). Dès que 2 doigts
 * touchent l'écran, il prend tout le geste jusqu'au dernier doigt levé et marque chaque toucher consommé : les gestes
 * à 1 doigt déjà commencés (glisser pour la chaîne, le volume ou la luminosité, toucher pour le menu ou les infos)
 * s'annulent d'eux-mêmes, comme le veut Compose pour un toucher consommé. À 1 doigt, il ne touche à rien.
 *
 * [cadre] est lu une fois, au 2e doigt posé, avec la taille de la zone touchée ; [etat] à chaque pas (la valeur du
 * moment). [surPas] reçoit chaque
 * nouvel état et l'échelle de l'écran rempli ; [surCran] quand l'échelle entre dans un cran ; [surFin] au dernier
 * doigt levé (ou si le geste est interrompu).
 */
fun Modifier.pincementVideo(
    actif: Boolean,
    etat: () -> ZoomVideo.Etat,
    cadre: (largeurEcran: Float, hauteurEcran: Float) -> ZoomVideo.Cadre?,
    surPas: (ZoomVideo.Etat, Float) -> Unit,
    surCran: () -> Unit,
    surFin: (ZoomVideo.Etat) -> Unit
): Modifier = pointerInput(actif) {
    if (!actif) return@pointerInput
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var cadreDuGeste: ZoomVideo.Cadre? = null
        var ecranRempli = ZoomVideo.ECHELLE_MIN
        var brute = ZoomVideo.ECHELLE_MIN
        var cranPrecedent: ZoomVideo.Cran? = null
        try {
            do {
                val evenement = awaitPointerEvent(PointerEventPass.Initial)
                val doigts = evenement.changes.count { it.pressed }
                if (cadreDuGeste == null && doigts >= ZoomVideo.DOIGTS) {
                    cadre(size.width.toFloat(), size.height.toFloat())?.let { c ->
                        cadreDuGeste = c
                        ecranRempli = ZoomVideo.echelleEcranRempli(c)
                        brute = etat().echelle
                        cranPrecedent = ZoomVideo.cran(brute, ecranRempli)
                    }
                }
                val c = cadreDuGeste
                if (c != null) {
                    if (doigts >= ZoomVideo.DOIGTS) {
                        // Échelle du geste gardée à part, bornée : un cran ne retient pas les doigts, et pincer
                        // au-delà de 100 % ou de 400 % ne s'accumule pas
                        brute = (brute * evenement.calculateZoom()).coerceIn(ZoomVideo.ECHELLE_MIN, ZoomVideo.ECHELLE_MAX)
                        val echelle = ZoomVideo.avecCrans(brute, ecranRempli)
                        // Centres calculés sur les mêmes doigts avant et après (Compose : posés aux 2 instants) :
                        // pas de saut quand un doigt se pose ou se lève
                        val avant = evenement.calculateCentroid(useCurrent = false)
                        val apres = evenement.calculateCentroid(useCurrent = true)
                        val actuel = etat()
                        val nouvel = if (avant != Offset.Unspecified && apres != Offset.Unspecified) {
                            ZoomVideo.pincer(actuel, echelle, avant.x, avant.y, apres.x, apres.y, c)
                        } else {
                            ZoomVideo.borner(actuel.copy(echelle = echelle), c)
                        }
                        surPas(nouvel, ecranRempli)
                        val cran = ZoomVideo.cran(nouvel.echelle, ecranRempli)
                        if (cran != null && cran != cranPrecedent) surCran()
                        cranPrecedent = cran
                    }
                    // Jusqu'au dernier doigt levé, même quand il n'en reste qu'un : il ne devient pas un glissement
                    evenement.changes.forEach { it.consume() }
                }
            } while (evenement.changes.any { it.pressed })
        } finally {
            if (cadreDuGeste != null) surFin(etat())
        }
    }
}

/**
 * La vue du lecteur agrandie par le zoom : mesurée « échelle × écran », placée en (decalageX, decalageY). L'état est
 * lu à la mesure, pas à la composition : un pincement remesure la vue sans recomposer l'écran de lecture.
 */
fun Modifier.agrandiPar(etat: () -> ZoomVideo.Etat): Modifier = layout { mesurable, contraintes ->
    val e = etat()
    if (!e.zoome || !contraintes.hasBoundedWidth || !contraintes.hasBoundedHeight) {
        val p = mesurable.measure(contraintes)
        layout(p.width, p.height) { p.place(0, 0) }
    } else {
        val p = mesurable.measure(
            Constraints.fixed(ZoomVideo.taille(e, contraintes.maxWidth), ZoomVideo.taille(e, contraintes.maxHeight))
        )
        layout(contraintes.maxWidth, contraintes.maxHeight) {
            p.place(e.decalageX.roundToInt(), e.decalageY.roundToInt())
        }
    }
}

/**
 * Sous-titres à leur place et à leur taille de 100 % malgré le zoom (util/ZoomVideo.sousTitres). Leur vue est dans le
 * cadre de la vidéo (exo_content_frame, Media3 1.9.4) : son coin est lu dans la mise en page réelle. À appeler après
 * chaque mise en page de ce cadre (taille) et à chaque déplacement (position).
 */
fun PlayerView.sousTitresAuZoom(etat: ZoomVideo.Etat) {
    val vue = subtitleView ?: return
    var x = 0f
    var y = 0f
    var v: View = vue
    while (v !== this) {
        x += v.left
        y += v.top
        v = v.parent as? View ?: return
    }
    val t = ZoomVideo.sousTitres(
        ZoomVideo.Etat(etat.echelle, etat.decalageX.roundToInt().toFloat(), etat.decalageY.roundToInt().toFloat()), x, y
    )
    vue.pivotX = 0f
    vue.pivotY = 0f
    vue.scaleX = t.echelle
    vue.scaleY = t.echelle
    vue.translationX = t.translationX
    vue.translationY = t.translationY
    // Ramenés dans la partie visible, ils peuvent sortir du cadre de la vidéo (bandes noires) : ne pas les y couper
    (vue.parent as? ViewGroup)?.clipChildren = !etat.zoome
}

/**
 * Le repère « Zoom 150 % » en haut au centre, pendant le geste et 1 s après. Lit ses états lui-même : le pincement ne
 * recompose que lui.
 */
@Composable
fun RepereZoom(texte: State<String>, enCours: State<Boolean>, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    val geste = enCours.value
    LaunchedEffect(geste) {
        if (geste) {
            visible = true
        } else if (visible) {
            kotlinx.coroutines.delay(ZoomVideo.REPERE_APRES_MS)
            visible = false
        }
    }
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Text(
            text = texte.value,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(top = 24.dp)
                .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}
