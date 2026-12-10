@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package be.sebo.besoplayer.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import be.sebo.besoplayer.util.RechercheActeur
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/**
 * Recherche par acteur et par réalisateur (10/12/2026, util/RechercheActeur) : les visages de la fiche, les cartes de
 * la recherche générale et la page de la personne. Télé : curseur blanc à texte noir (CurseurTv), comme le reste.
 */

/**
 * Ce que la fiche passe à sa rangée de visages : l'ouverture d'un visage, si une page la recouvre (le curseur revient
 * alors sur le visage quand elle se ferme), et le glissement de la télé à rendre à la rangée (la fiche impose le sien
 * à sa liste, qui ne vaut pas pour une rangée de côté).
 */
data class VisagesFiche(
    val onVisage: (RechercheActeur.Visage) -> Unit,
    val recouverte: Boolean,
    val specRangee: BringIntoViewSpec?
)

val LocalVisagesFiche = compositionLocalOf<VisagesFiche?> { null }

/** Photo ronde d'une personne, ses initiales tant qu'elle manque ou se charge. */
@Composable
fun PhotoRonde(photo: String?, nom: String, taille: Dp, bord: Color, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(taille)
            .clip(CircleShape)
            .background(Color(0xFF2A2A35))
            .border(2.dp, bord, CircleShape)
    ) {
        Text(
            text = RechercheActeur.initiales(nom),
            color = Color.White.copy(alpha = 0.7f),
            fontWeight = FontWeight.Bold,
            fontSize = (taille.value / 3f).sp
        )
        if (!photo.isNullOrBlank()) {
            AsyncImage(model = photo, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** Un visage : photo ronde, nom, rôle. Sous le curseur de la télé : fond blanc, texte noir. */
@Composable
fun CarteVisage(visage: RechercheActeur.Visage, estTele: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var choisi by remember { mutableStateOf(false) }
    val echelle by animateFloatAsState(if (choisi) 1.06f else 1f, label = "echelleVisage")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(if (estTele) 116.dp else 86.dp)
            .scale(echelle)
            .onFocusChanged { choisi = it.isFocused }
            .clip(RoundedCornerShape(14.dp))
            .background(if (choisi) CurseurTv.fond else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp)
    ) {
        PhotoRonde(
            photo = visage.photo,
            nom = visage.nom,
            taille = if (estTele) 84.dp else 64.dp,
            bord = if (choisi) CurseurTv.texte else Color.White.copy(alpha = 0.18f)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = visage.nom,
            color = if (choisi) CurseurTv.texte else Color.White,
            fontSize = if (estTele) 14.sp else 12.sp,
            lineHeight = if (estTele) 16.sp else 14.sp,
            fontWeight = if (choisi) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        val role = visage.role
        if (!role.isNullOrBlank()) {
            Text(
                text = role,
                color = if (choisi) CurseurTv.texteDiscret else Color.Gray,
                fontSize = if (estTele) 12.sp else 11.sp,
                lineHeight = if (estTele) 14.sp else 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * La rangée des visages d'une fiche (remplace le « Casting » en texte). OK ou un toucher ouvre la page de la personne ;
 * quand elle se referme, le curseur de la télé revient sur le visage d'où l'on venait.
 */
@Composable
fun RangeeVisages(visages: List<RechercheActeur.Visage>, estTele: Boolean, modifier: Modifier = Modifier) {
    val fiche = LocalVisagesFiche.current ?: return
    var dernier by remember(visages) { mutableIntStateOf(-1) }
    val retour = remember { FocusRequester() }
    LaunchedEffect(fiche.recouverte) {
        if (estTele && !fiche.recouverte && dernier >= 0) {
            delay(150)
            runCatching { retour.requestFocus() }
        }
    }
    val rangee: @Composable () -> Unit = {
        LazyRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (estTele) 8.dp else 4.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
        ) {
            itemsIndexed(visages, key = { i, v -> "${v.id ?: 0}_$i" }) { i, v ->
                CarteVisage(
                    visage = v,
                    estTele = estTele,
                    onClick = {
                        dernier = i
                        fiche.onVisage(v)
                    },
                    modifier = if (i == dernier) Modifier.focusRequester(retour) else Modifier
                )
            }
        }
    }
    val spec = fiche.specRangee
    if (spec != null) CompositionLocalProvider(LocalBringIntoViewSpec provides spec) { rangee() } else rangee()
}

/** Une personne dans l'onglet « Acteurs » de la recherche générale. */
@Composable
fun CartePersonne(personne: RechercheActeur.Personne, estTele: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CarteVisage(
        visage = RechercheActeur.Visage(
            id = personne.id,
            nom = personne.nom,
            role = personne.metier.ifBlank { personne.connuPour.firstOrNull() },
            photo = personne.photo,
            metier = personne.metier
        ),
        estTele = estTele,
        onClick = onClick,
        modifier = modifier
    )
}

/** La carte « Avec … » en tête de la recherche générale : la personne que la recherche désigne clairement. */
@Composable
fun CarteAvecPersonne(personne: RechercheActeur.Personne, estTele: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var choisi by remember { mutableStateOf(false) }
    val echelle by animateFloatAsState(if (choisi) 1.03f else 1f, label = "echelleAvec")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .scale(echelle)
            .onFocusChanged { choisi = it.isFocused }
            .clip(RoundedCornerShape(16.dp))
            .background(if (choisi) CurseurTv.fond else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        PhotoRonde(
            photo = personne.photo,
            nom = personne.nom,
            taille = if (estTele) 88.dp else 64.dp,
            bord = if (choisi) CurseurTv.texte else Color.White.copy(alpha = 0.2f)
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "Avec ${personne.nom}",
                color = if (choisi) CurseurTv.texte else Color.White,
                fontSize = if (estTele) 22.sp else 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sous = RechercheActeur.sousTitre(personne)
            if (sous.isNotBlank()) {
                Text(
                    text = sous,
                    color = if (choisi) CurseurTv.texteDiscret else Color.Gray,
                    fontSize = if (estTele) 14.sp else 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Ses films et séries dans vos comptes",
                color = if (choisi) CurseurTv.texte else MaterialTheme.colorScheme.primary,
                fontSize = if (estTele) 13.sp else 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/** Une œuvre de la page : affiche, titre, année et compte. [grise] : absente des comptes. */
@Composable
private fun CarteTitreActeur(
    titre: String,
    ligne: String,
    role: String?,
    affiche: String?,
    estTele: Boolean,
    grise: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var choisi by remember { mutableStateOf(false) }
    val echelle by animateFloatAsState(if (choisi) 1.06f else 1f, label = "echelleTitre")
    val gris = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    Column(
        modifier = modifier
            .width(if (estTele) 136.dp else 108.dp)
            .scale(echelle)
            .alpha(if (grise && !choisi) 0.5f else 1f)
            .onFocusChanged { choisi = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .background(if (choisi) CurseurTv.fond else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF222222))
        ) {
            Icon(Icons.Default.Movie, contentDescription = null, tint = Color.White.copy(alpha = 0.3f), modifier = Modifier.size(32.dp))
            if (!affiche.isNullOrBlank()) {
                AsyncImage(
                    model = affiche,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    colorFilter = if (grise) gris else null
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = titre,
            color = if (choisi) CurseurTv.texte else Color.White,
            fontSize = if (estTele) 13.sp else 12.sp,
            lineHeight = if (estTele) 15.sp else 14.sp,
            fontWeight = if (choisi) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = ligne,
            color = if (choisi) CurseurTv.texteDiscret else Color.Gray,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!role.isNullOrBlank()) {
            Text(
                text = role,
                color = if (choisi) CurseurTv.texteDiscret else Color.Gray,
                fontSize = 11.sp,
                fontStyle = FontStyle.Italic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TitreRangee(texte: String, estTele: Boolean) {
    Text(
        text = texte,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        fontSize = if (estTele) 18.sp else 16.sp,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
    )
}

/** Rend aux rangées de côté le glissement normal de la télé ([spec] null : rien à changer). */
@Composable
private fun AvecGlissement(spec: BringIntoViewSpec?, contenu: @Composable () -> Unit) {
    if (spec != null) CompositionLocalProvider(LocalBringIntoViewSpec provides spec) { contenu() } else contenu()
}

/** Une rangée de titres présents dans les comptes ; [premier] : le curseur d'arrivée, [retour] : celui d'où l'on revient. */
@Composable
private fun RangeeDisponibles(
    titre: String,
    liste: List<RechercheActeur.Disponible>,
    estTele: Boolean,
    premier: FocusRequester?,
    retour: FocusRequester,
    retourVers: String?,
    specRangee: BringIntoViewSpec?,
    onTitre: (RechercheActeur.Disponible, List<RechercheActeur.Disponible>) -> Unit
) {
    val depart = remember(liste, retourVers) { liste.indexOfFirst { it.item.id == retourVers }.coerceAtLeast(0) }
    val etat = rememberLazyListState(initialFirstVisibleItemIndex = depart)
    TitreRangee(titre, estTele)
    AvecGlissement(specRangee) {
    LazyRow(
        state = etat,
        horizontalArrangement = Arrangement.spacedBy(if (estTele) 10.dp else 6.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        itemsIndexed(liste, key = { _, d -> d.item.id }) { i, d ->
            val m = Modifier
                .then(if (i == 0 && premier != null) Modifier.focusRequester(premier) else Modifier)
                .then(if (d.item.id == retourVers) Modifier.focusRequester(retour) else Modifier)
            CarteTitreActeur(
                titre = d.oeuvre.titre,
                ligne = listOfNotNull(d.oeuvre.annee.toString(), d.compte).joinToString(" · "),
                role = d.oeuvre.role,
                affiche = d.oeuvre.affiche ?: d.item.logo,
                estTele = estTele,
                grise = false,
                onClick = { onTitre(d, liste) },
                modifier = m
            )
        }
    }
    } // AvecGlissement
}

/**
 * La page d'un acteur ou d'un réalisateur : ses films puis ses séries présents dans les comptes actifs (un titre par
 * compte, les plus récents d'abord), puis le reste de sa filmographie en grisé. Dessinée par-dessus tout ; le curseur
 * de la télé n'en sort pas. Retour la ferme. [retourVers] : le titre dont la fiche vient de se fermer, où le curseur
 * revient.
 */
@Composable
fun PageActeurOverlay(
    page: RechercheActeur.Page,
    estTele: Boolean,
    retourVers: String?,
    onFermer: () -> Unit,
    onTitre: (RechercheActeur.Disponible, List<RechercheActeur.Disponible>) -> Unit,
    onAbsente: (RechercheActeur.Oeuvre, List<RechercheActeur.Oeuvre>) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onFermer() }
    // Glissement de la page sur la télé (vu sur le banc le 10/12/2026) : celui de la télé place la rangée choisie au
    // tiers et poussait son titre (« Pas dans vos comptes ») hors de l'écran. Ici, le moins de glissement possible,
    // en gardant au-dessus de l'affiche la place du titre de sa rangée. Les rangées de côté gardent celui de la télé.
    val specTele = LocalBringIntoViewSpec.current
    val margeTitre = with(androidx.compose.ui.platform.LocalDensity.current) { 52.dp.toPx() }
    val specPage = remember(margeTitre) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val fin = offset + size
                return when {
                    offset >= margeTitre && fin <= containerSize -> 0f
                    offset < margeTitre -> offset - margeTitre
                    else -> minOf(fin - containerSize, offset - margeTitre)
                }
            }
        }
    }
    val personne = page.personne
    val entete = remember { FocusRequester() }
    val premier = remember { FocusRequester() }
    val retour = remember { FocusRequester() }
    var enteteChoisi by remember { mutableStateOf(false) }
    val premiereRangee = when {
        page.films.isNotEmpty() -> 0
        page.series.isNotEmpty() -> 1
        page.absentes.isNotEmpty() -> 2
        else -> -1
    }
    val retourPresent = retourVers != null &&
        (page.films.any { it.item.id == retourVers } || page.series.any { it.item.id == retourVers } ||
            page.absentes.any { RechercheActeur.idTmdb(it) == retourVers })
    val specRangee = if (estTele) specTele else null

    // Télé : le curseur passe tout de suite sur la page (sinon il resterait sur la fiche dessous), puis sur le
    // premier titre, ou sur celui dont on revient
    LaunchedEffect(personne.id) {
        if (estTele) {
            delay(60)
            runCatching { entete.requestFocus() }
        }
    }
    LaunchedEffect(personne.id, page.chargement) {
        if (!estTele || page.chargement || premiereRangee < 0) return@LaunchedEffect
        delay(150)
        val pris = if (retourPresent) runCatching { retour.requestFocus() }.getOrDefault(false) else false
        if (!pris) runCatching { premier.requestFocus() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(10000f)
            .background(Color(0xFF0F0F14))
            // Le curseur ne sort pas de la page : la fiche ou la recherche dessous ne le prennent pas
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup()
            // Les touchers s'arrêtent ici (sans rendre la page elle-même sélectionnable)
            .pointerInput(Unit) { detectTapGestures { } }
            .systemBarsPadding()
            .padding(horizontal = if (estTele) 48.dp else 16.dp, vertical = if (estTele) 28.dp else 12.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (estTele) Modifier
                            .focusRequester(entete)
                            .onFocusChanged { enteteChoisi = it.isFocused }
                            .focusable()
                        else Modifier
                    )
                    .padding(bottom = 8.dp)
            ) {
                PhotoRonde(
                    photo = personne.photo,
                    nom = personne.nom,
                    taille = if (estTele) 96.dp else 64.dp,
                    bord = Color.White.copy(alpha = 0.2f)
                )
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = personne.nom,
                        color = if (enteteChoisi) CurseurTv.texte else Color.White,
                        fontSize = if (estTele) 30.sp else 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .background(if (enteteChoisi) CurseurTv.fond else Color.Transparent, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp)
                    )
                    val sous = RechercheActeur.sousTitre(personne)
                    if (sous.isNotBlank()) {
                        Text(
                            text = sous,
                            color = Color.Gray,
                            fontSize = if (estTele) 15.sp else 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                    Text(
                        text = RechercheActeur.resume(page),
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = if (estTele) 15.sp else 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
                if (page.chargement) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 3.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (!estTele) {
                    IconButton(onClick = onFermer) {
                        Icon(Icons.Default.Close, contentDescription = "Fermer", tint = Color.White)
                    }
                }
            }

            AvecGlissement(if (estTele) specPage else null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                if (page.films.isNotEmpty()) {
                    RangeeDisponibles(
                        titre = "🎬 Films (${page.films.size})",
                        liste = page.films,
                        estTele = estTele,
                        premier = if (premiereRangee == 0) premier else null,
                        retour = retour,
                        retourVers = retourVers,
                        specRangee = specRangee,
                        onTitre = onTitre
                    )
                }
                if (page.series.isNotEmpty()) {
                    RangeeDisponibles(
                        titre = "🍿 Séries (${page.series.size})",
                        liste = page.series,
                        estTele = estTele,
                        premier = if (premiereRangee == 1) premier else null,
                        retour = retour,
                        retourVers = retourVers,
                        specRangee = specRangee,
                        onTitre = onTitre
                    )
                }
                if (page.absentes.isNotEmpty()) {
                    // OK ouvre la fiche de l'œuvre, comme une tendance (résumé, visages, recherche dans les comptes) :
                    // sur la télé, un petit message ne s'afficherait pas ici (seulement dans la liste des chaînes)
                    TitreRangee("Pas dans vos comptes (${page.absentes.size})", estTele)
                    val departAbsentes = remember(page.absentes, retourVers) {
                        page.absentes.indexOfFirst { RechercheActeur.idTmdb(it) == retourVers }.coerceAtLeast(0)
                    }
                    val etatAbsentes = rememberLazyListState(initialFirstVisibleItemIndex = departAbsentes)
                    AvecGlissement(specRangee) {
                        LazyRow(
                            state = etatAbsentes,
                            horizontalArrangement = Arrangement.spacedBy(if (estTele) 10.dp else 6.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsIndexed(page.absentes, key = { _, o -> RechercheActeur.cle(o) }) { i, o ->
                                CarteTitreActeur(
                                    titre = o.titre,
                                    ligne = "${o.annee} · ${if (o.serie) "Série" else "Film"}",
                                    role = o.role,
                                    affiche = o.affiche,
                                    estTele = estTele,
                                    grise = true,
                                    onClick = { onAbsente(o, page.absentes) },
                                    modifier = Modifier
                                        .then(if (i == 0 && premiereRangee == 2) Modifier.focusRequester(premier) else Modifier)
                                        .then(if (RechercheActeur.idTmdb(o) == retourVers) Modifier.focusRequester(retour) else Modifier)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
            } // AvecGlissement de la page
        }
    }
}
