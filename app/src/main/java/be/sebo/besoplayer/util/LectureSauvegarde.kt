package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.BackupData
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * Lecture d'un fichier de sauvegarde, quelle que soit la version de BesoPlayer qui l'a écrit (24/11/2026).
 *
 * Gson ne connaît pas les valeurs par défaut de Kotlin : un champ absent du fichier reste vide (null), même
 * quand le modèle le déclare obligatoire, et l'import s'arrête plus loin avec
 * « Attempt to invoke virtual method 'java.lang.Class java.lang.Object.getClass()' on a null object reference ».
 * Cas réel : les sauvegardes faites avant les profils (septembre-octobre 2026) n'ont pas de profileId dans la
 * progression, et la base l'exige (clé primaire profileId + mediaId).
 *
 * Ici, avant la conversion :
 *  - un champ obligatoire dont la valeur est évidente est complété : profil principal pour la progression,
 *    groupe « Mes Radios » pour une radio, adresse comme identifiant d'un favori, listes DNS vides ;
 *  - un élément privé de ce qui le définit (compte sans adresse, progression sans média…) est écarté et compté.
 * Une sauvegarde récente passe telle quelle.
 */
object LectureSauvegarde {

    /** Identifiant du profil principal (UserProfile.DEFAULT_USER, valeur par défaut de PlaybackProgress). */
    const val PROFIL_PRINCIPAL = "default"

    /** Groupe par défaut d'une radio (RadioItem). */
    const val GROUPE_RADIOS = "Mes Radios"

    data class Lecture(val sauvegarde: BackupData, val elementsEcartes: Int)

    /**
     * Rend null si le texte n'est pas une sauvegarde (vide, ou pas un objet JSON).
     * Un texte qui n'est pas du JSON lève l'erreur de Gson, comme avant.
     */
    fun lire(json: String, gson: Gson = Gson()): Lecture? {
        val racine: JsonElement? = gson.fromJson(json, JsonElement::class.java)
        if (racine == null || !racine.isJsonObject) return null
        val objet = racine.asJsonObject
        var ecartes = 0

        fun liste(nom: String, obligatoires: List<String>, completer: (JsonObject) -> Unit = {}) {
            val valeur = objet.get(nom) ?: return
            if (!valeur.isJsonArray) {
                objet.remove(nom)
                return
            }
            val propre = JsonArray()
            for (element in valeur.asJsonArray) {
                if (element == null || !element.isJsonObject) {
                    ecartes++
                    continue
                }
                val o = element.asJsonObject
                completer(o)
                if (obligatoires.all { present(o, it) }) propre.add(o) else ecartes++
            }
            objet.add(nom, propre)
        }

        liste("accounts", listOf("name", "url"))
        liste("epgSources", listOf("name", "url"))
        liste("favorites", listOf("title", "url")) { completerParAdresse(it) }
        liste("history", listOf("title", "url")) { completerParAdresse(it) }
        liste("radios", listOf("name", "url")) { if (vide(it, "group")) it.addProperty("group", GROUPE_RADIOS) }
        liste("playbackProgress", listOf("mediaId")) {
            if (vide(it, "profileId")) it.addProperty("profileId", PROFIL_PRINCIPAL)
        }
        liste("profiles", listOf("id", "name")) {
            // Valeurs d'usine de UserProfile.
            if (vide(it, "iconName")) it.addProperty("iconName", "Person")
            if (vide(it, "avatarColorHex")) it.addProperty("avatarColorHex", "#3F51B5")
        }

        // DNS : sans fournisseur choisi, la rubrique n'a pas de sens ; les deux listes peuvent manquer.
        objet.get("dnsSettings")?.let { dns ->
            if (!dns.isJsonObject || !present(dns.asJsonObject, "selectedProvider")) {
                objet.remove("dnsSettings")
            } else {
                val o = dns.asJsonObject
                for (champ in listOf("customProviders", "hiddenProviders")) {
                    val l = o.get(champ)
                    if (l == null || !l.isJsonArray) o.add(champ, JsonArray())
                }
            }
        }
        // Rubriques aux champs tous facultatifs : seulement écartées si elles ne sont pas des objets.
        for (nom in listOf("traktAuth", "tmdbSettings", "reglages")) {
            val v = objet.get(nom)
            if (v != null && !v.isJsonNull && !v.isJsonObject) objet.remove(nom)
        }

        val sauvegarde = gson.fromJson(objet, BackupData::class.java) ?: return null
        return Lecture(sauvegarde, ecartes)
    }

    /** Un favori ou une entrée d'historique sans identifiant prend son adresse, comme dans PlaylistItem. */
    private fun completerParAdresse(o: JsonObject) {
        if (vide(o, "id") && present(o, "url")) o.add("id", o.get("url"))
    }

    /** Valeur simple présente (texte, nombre ou booléen), même vide. */
    private fun present(o: JsonObject, champ: String): Boolean {
        val v = o.get(champ) ?: return false
        return !v.isJsonNull && v.isJsonPrimitive
    }

    /** Absent, null ou texte blanc. */
    private fun vide(o: JsonObject, champ: String): Boolean {
        if (!present(o, champ)) return true
        return o.get(champ).asString.isBlank()
    }
}
