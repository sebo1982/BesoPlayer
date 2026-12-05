package be.sebo.besoplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.sebo.besoplayer.util.SautListe
import kotlin.math.roundToInt

/** Place gardée à droite de la liste pour la barre (télé seulement). */
val LARGEUR_BARRE_TELE = 14.dp

/**
 * État de la barre de défilement d'une liste de la télé (03/12/2026, voir util/SautListe) : a-t-elle le curseur,
 * quelle ligne vise-t-elle, et d'où venait le curseur (Retour l'y ramène, à la même place à l'écran).
 */
@Stable
class EtatBarreTele {
    /** La barre a le curseur : le repère et la bulle sont affichés. */
    var active by mutableStateOf(false)
    /** Ligne visée (index dans la liste) : OK ou gauche y posent le curseur. */
    var repere by mutableIntStateOf(0)
    /** Ligne qui avait le curseur avant la barre, et où était la liste. */
    var departId: String? = null
    var departPremier = 0
    var departDecalage = 0
    /** Heure du dernier saut (touche tenue : un saut toutes les SautListe.INTERVALLE_REPETITION_MS au plus). */
    var dernierSaut = 0L
}

/**
 * La barre, au bord droit de la liste : une piste fine et un rond qui suit la liste, visible dès que la liste
 * dépasse l'écran. Elle prend le curseur (flèche droite depuis une ligne, voir ChannelListScreen) : le rond passe
 * alors à la couleur principale. Le dessin lit la position de la liste au moment de dessiner, sans recomposer.
 *
 * [onEntree] est appelé quand elle reçoit le curseur (noter la ligne de départ), [onGeste] pour chaque geste
 * (haut, bas : à chaque appui et répétition permise ; poser, annuler : au relâchement), avec la durée de l'appui.
 */
@Composable
fun BarreDefilementTele(
    listState: LazyListState,
    etat: EtatBarreTele,
    focusRequester: FocusRequester,
    onEntree: () -> Unit,
    onGeste: (geste: SautListe.Geste, dureeAppuiMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val utile by remember(listState) { derivedStateOf { listState.canScrollForward || listState.canScrollBackward } }
    val couleurActive = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .width(LARGEUR_BARRE_TELE)
            .fillMaxHeight()
            .padding(start = 4.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
            .focusRequester(focusRequester)
            .onFocusChanged {
                if (it.isFocused && !etat.active) onEntree()
                etat.active = it.isFocused
            }
            .onKeyEvent { event ->
                val natif = event.nativeKeyEvent
                when (val geste = SautListe.gesteBarre(event.key.nativeKeyCode)) {
                    SautListe.Geste.AUTRE -> false
                    SautListe.Geste.MONTER, SautListe.Geste.DESCENDRE -> {
                        if (event.type == KeyEventType.KeyDown &&
                            SautListe.sautPermis(natif.repeatCount > 0, natif.eventTime, etat.dernierSaut)
                        ) {
                            etat.dernierSaut = natif.eventTime
                            onGeste(geste, natif.eventTime - natif.downTime)
                        }
                        true
                    }
                    // Geste au relâchement (appui gardé) : la ligne qui reçoit le curseur ne voit pas la fin de la touche
                    SautListe.Geste.POSER, SautListe.Geste.ANNULER -> {
                        if (event.type == KeyEventType.KeyUp && !natif.isCanceled) onGeste(geste, 0L)
                        true
                    }
                }
            }
            .focusable(enabled = utile)
            .drawBehind {
                if (!utile) return@drawBehind
                val info = listState.layoutInfo
                val lignes = info.visibleItemsInfo
                val total = info.totalItemsCount
                if (lignes.isEmpty() || total <= 0) return@drawBehind
                val premiere = lignes.first()
                val fraction = if (premiere.size > 0) (-premiere.offset).toFloat() / premiere.size else 0f
                val rond = SautListe.rond(premiere.index + fraction.coerceIn(0f, 1f), lignes.size.toFloat(), total)
                val arrondi = CornerRadius(size.width / 2f, size.width / 2f)
                drawRoundRect(
                    color = Color.White.copy(alpha = if (etat.active) 0.22f else 0.10f),
                    cornerRadius = arrondi
                )
                drawRoundRect(
                    color = if (etat.active) couleurActive else Color.White.copy(alpha = 0.40f),
                    topLeft = Offset(0f, rond.debut * size.height),
                    size = Size(size.width, (rond.taille * size.height).coerceAtLeast(size.width)),
                    cornerRadius = arrondi
                )
            }
    )
}

/**
 * Pendant que la barre a le curseur : un cadre sur la ligne visée, et une bulle à la hauteur du rond avec son
 * titre et sa place (« Matrix · 1 240 / 5 630 »). À poser par-dessus la liste et la barre, même hauteur qu'elles.
 */
@Composable
fun RepereBarreTele(
    listState: LazyListState,
    etat: EtatBarreTele,
    titreDeLigne: (Int) -> String?,
    modifier: Modifier = Modifier
) {
    if (!etat.active) return
    val densite = LocalDensity.current
    val couleurActive = MaterialTheme.colorScheme.primary
    // clipToBounds : le cadre d'une ligne à peine entrée dans la liste ne se dessine jamais sous son bord (04/12)
    BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds()) {
        val info = listState.layoutInfo
        val total = info.totalItemsCount
        val repere = etat.repere
        val ligne = info.visibleItemsInfo.firstOrNull { it.index == repere }
        if (ligne != null) {
            Box(
                modifier = Modifier
                    .padding(end = LARGEUR_BARRE_TELE)
                    .offset { IntOffset(0, ligne.offset) }
                    .fillMaxWidth()
                    .height(with(densite) { ligne.size.toDp() })
                    .background(couleurActive.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                    .border(2.dp, Color.White, RoundedCornerShape(8.dp))
            )
        }
        if (total > 0) {
            val hauteur = constraints.maxHeight
            val lignes = info.visibleItemsInfo
            val premiere = lignes.firstOrNull()
            val rond = if (premiere == null) SautListe.Rond(0f, 1f) else {
                val fraction = if (premiere.size > 0) (-premiere.offset).toFloat() / premiere.size else 0f
                SautListe.rond(premiere.index + fraction.coerceIn(0f, 1f), lignes.size.toFloat(), total)
            }
            val texte = listOfNotNull(titreDeLigne(repere)?.takeIf { it.isNotBlank() }, SautListe.position(repere, total))
                .joinToString(" · ")
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = LARGEUR_BARRE_TELE + 6.dp)
                    .widthIn(max = 260.dp)
                    // Centrée sur le rond, sans sortir de la liste
                    .layout { mesurable, contraintes ->
                        val p = mesurable.measure(contraintes)
                        layout(p.width, p.height) {
                            val centre = (rond.debut + rond.taille / 2f) * hauteur
                            val y = (centre - p.height / 2f).roundToInt().coerceIn(0, (hauteur - p.height).coerceAtLeast(0))
                            p.place(0, y)
                        }
                    },
                color = Color.Black.copy(alpha = 0.88f),
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(2.dp, couleurActive)
            ) {
                Text(
                    text = texte,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}
