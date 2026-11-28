package be.sebo.besoplayer.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Sur la télé, une mise à jour de listes en fond se tient hors des vidéos (28/11/2026) : elle attend un moment sans
 * vidéo, et s'arrête si une vidéo démarre en route, pour recommencer après. Le 27/11, la règle n'était regardée
 * qu'au départ : une mise à jour commencée avant la vidéo continuait pendant.
 * Durées courtes et réelles (runBlocking), avec de larges marges.
 */
class HorsVideoTest {

    @Test
    fun sansVideoLeTravailSeFaitApresLeCalme() = runBlocking {
        val video = MutableStateFlow(false)
        var faits = 0
        val debut = System.nanoTime()
        val interruptions = HorsVideo.faire(video, calmeMs = 100) { faits++ }
        val ecouleMs = (System.nanoTime() - debut) / 1_000_000
        assertEquals(1, faits)
        assertEquals(0, interruptions)
        assertTrue("attendu au moins 100 ms de calme, vu $ecouleMs ms", ecouleMs >= 100)
    }

    @Test
    fun uneVideoQuiDemarreArreteLeTravailQuiRecommenceApres() = runBlocking {
        val video = MutableStateFlow(false)
        var debuts = 0
        var finis = 0
        val etapes = mutableListOf<String>()
        val resultat = async {
            HorsVideo.faire(video, calmeMs = 50, noter = { etapes += it }) {
                debuts++
                delay(400)
                finis++
            }
        }
        delay(200)
        assertEquals(1, debuts)
        video.value = true // une vidéo démarre pendant la mise à jour
        delay(100)
        assertEquals("le travail doit s'arrêter, pas finir", 0, finis)
        video.value = false
        assertEquals(1, resultat.await())
        assertEquals(2, debuts)
        assertEquals(1, finis)
        assertTrue(etapes.toString(), etapes.any { it.startsWith("interrompue") })
    }

    @Test
    fun unChangementDeChaineNeLancePasLeTravail() = runBlocking {
        val video = MutableStateFlow(true)
        var debuts = 0
        val etapes = mutableListOf<String>()
        val resultat = async { HorsVideo.faire(video, calmeMs = 250, noter = { etapes += it }) { debuts++ } }
        delay(50)
        assertEquals(0, debuts)
        assertTrue(etapes.toString(), etapes.contains("reportée : vidéo en cours"))
        video.value = false // on change de chaîne...
        delay(60)
        video.value = true // ... la suivante démarre aussitôt
        delay(400)
        assertEquals("un simple changement de chaîne ne doit pas lancer la mise à jour", 0, debuts)
        video.value = false
        assertEquals(0, resultat.await())
        assertEquals(1, debuts)
    }

    @Test
    fun travailQuiAvaleLArretEstQuandMemeRefait() = runBlocking {
        // Un dépôt qui transforme l'arrêt en simple échec (runCatching) et rend la main normalement
        val video = MutableStateFlow(false)
        var debuts = 0
        val resultat = async {
            HorsVideo.faire(video, calmeMs = 30) {
                debuts++
                try { delay(400) } catch (_: CancellationException) { /* avalé */ }
            }
        }
        delay(150)
        video.value = true
        delay(80)
        video.value = false
        assertEquals(1, resultat.await())
        assertEquals(2, debuts)
    }

    @Test
    fun unArretDeLAppelantEstTransmisSansRecommencer() = runBlocking {
        val video = MutableStateFlow(false)
        var debuts = 0
        val tache = launch { HorsVideo.faire(video, calmeMs = 20) { debuts++; delay(10_000) } }
        delay(150)
        tache.cancelAndJoin()
        assertTrue(tache.isCancelled)
        delay(100)
        assertEquals(1, debuts)
    }

    @Test
    fun uneErreurDuTravailEstTransmise() = runBlocking {
        val video = MutableStateFlow(false)
        try {
            HorsVideo.faire(video, calmeMs = 10) { throw IllegalStateException("serveur") }
            fail("l'erreur devait remonter")
        } catch (e: IllegalStateException) {
            assertEquals("serveur", e.message)
        }
    }
}
