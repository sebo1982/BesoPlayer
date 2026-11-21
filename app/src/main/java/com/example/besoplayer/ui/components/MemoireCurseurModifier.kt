package com.example.besoplayer.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import com.example.besoplayer.util.MemoireCurseur

/** Mémoire du curseur d'un écran de la télé (voir util/MemoireCurseur). */
typealias MemoireCurseurTele = MemoireCurseur<CibleCurseur>

/**
 * Inscrit l'élément dans [memoire] sous [cle] tant qu'il est affiché, et note qu'il a eu le curseur.
 * À placer AVANT le clic de l'élément (dans son modifier) : la demande vise le premier élément sélectionnable
 * qui suit. Sans état Compose : un nœud de modificateur, comme focusRequester.
 */
fun Modifier.memoireCurseur(memoire: MemoireCurseurTele, cle: String): Modifier =
    this then MemoireCurseurElement(memoire, cle)

private data class MemoireCurseurElement(
    val memoire: MemoireCurseurTele,
    val cle: String
) : ModifierNodeElement<CibleCurseur>() {
    override fun create() = CibleCurseur(memoire, cle)
    override fun update(node: CibleCurseur) = node.changer(memoire, cle)
    override fun InspectorInfo.inspectableProperties() {
        name = "memoireCurseur"
        properties["cle"] = cle
    }
}

class CibleCurseur internal constructor(
    private var memoire: MemoireCurseurTele,
    private var cle: String
) : Modifier.Node(), FocusRequesterModifierNode, FocusEventModifierNode, GlobalPositionAwareModifierNode {

    private var coordonnees: LayoutCoordinates? = null

    override fun onAttach() {
        memoire.inscrire(cle, this)
    }

    override fun onDetach() {
        memoire.desinscrire(cle, this)
        coordonnees = null
    }

    internal fun changer(nouvelle: MemoireCurseurTele, nouvelleCle: String) {
        if (nouvelle === memoire && nouvelleCle == cle) return
        if (isAttached) memoire.desinscrire(cle, this)
        memoire = nouvelle
        cle = nouvelleCle
        if (isAttached) memoire.inscrire(cle, this)
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus) memoire.noter(cle)
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        coordonnees = coordinates
    }

    /**
     * L'élément est-il vraiment à l'écran ? Un élément d'une liste préparé à l'avance n'a jamais été placé
     * (pas de position), et un élément sorti de la liste a une surface visible nulle : dans ces deux cas,
     * on ne lui donne pas le curseur (il serait invisible).
     */
    fun estVisible(): Boolean {
        val c = coordonnees ?: return false
        if (!isAttached || !c.isAttached) return false
        val r = c.boundsInWindow()
        return r.width > 1f && r.height > 1f
    }

    /** Donne le curseur à l'élément s'il est à l'écran ; vrai s'il l'a pris. */
    fun demander(): Boolean = isAttached && estVisible() && requestFocus()
}
