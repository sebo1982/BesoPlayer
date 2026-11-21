package com.example.besoplayer.util

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import io.nayuki.qrcodegen.QrCode

/**
 * Fabrique les codes QR sur l'appareil, sans aucun service en ligne.
 *
 * Avant, l'image était demandée à api.qrserver.com, qui recevait donc le contenu du code :
 * l'adresse locale, le port et le modèle de la télé (jumelage BesoLink), ou le code d'activation Trakt.
 * Maintenant rien ne sort du réseau local, et le code s'affiche même sans internet.
 */
object CodeQr {

    /**
     * Marge claire autour du code, en modules. La norme en demande 4 ; les écrans de BesoPlayer posent
     * déjà le code dans une boîte blanche avec sa propre marge, on garde donc des modules plus gros.
     */
    const val MARGE = 2

    /**
     * Grille du code, marge comprise : true = module foncé. Ligne par ligne, de haut en bas.
     * Logique pure, testable sans Android.
     * @throws IllegalArgumentException si le texte est trop long pour un code QR.
     */
    fun grille(texte: String, marge: Int = MARGE): Array<BooleanArray> {
        val qr = QrCode.encodeText(texte, QrCode.Ecc.MEDIUM)
        val cote = qr.size + 2 * marge
        return Array(cote) { y -> BooleanArray(cote) { x -> qr.getModule(x - marge, y - marge) } }
    }

    /**
     * Image du code, noir sur blanc, chaque module faisant [pixelsParModule] pixels de côté.
     * Afficher avec FilterQuality.None pour garder des bords nets.
     * Renvoie null si le code ne peut pas être fabriqué (texte trop long).
     */
    fun image(texte: String, pixelsParModule: Int = 8): Bitmap? = try {
        val g = grille(texte)
        val cote = g.size * pixelsParModule
        val pixels = IntArray(cote * cote)
        for (y in 0 until cote) {
            val ligne = g[y / pixelsParModule]
            val debut = y * cote
            for (x in 0 until cote) {
                pixels[debut + x] = if (ligne[x / pixelsParModule]) Color.BLACK else Color.WHITE
            }
        }
        // RGB_565 : deux octets par pixel au lieu de quatre, sans perte pour du noir et blanc.
        Bitmap.createBitmap(pixels, cote, cote, Bitmap.Config.RGB_565)
    } catch (e: Exception) {
        Log.e("CodeQr", "Code QR impossible à fabriquer", e)
        null
    }
}
