package com.example.besoplayer.util

import androidx.media3.common.PlaybackException
import com.google.gson.JsonSyntaxException
import com.google.gson.stream.MalformedJsonException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

/** Les messages montrés à l'écran sont clairs, en français, et ne recopient jamais une adresse ni un identifiant. */
class MessageErreurTest {

    @Test
    fun adresseDuServeurIntrouvable() {
        val m = MessageErreur.pour(java.net.UnknownHostException("Unable to resolve host \"serveur.exemple\""))
        assertTrue(m, m.contains("introuvable"))
        assertFalse(m, m.contains("serveur.exemple"))
    }

    @Test
    fun delaiDepasseMemeQuandLErreurEstEnveloppee() {
        val m = MessageErreur.pour(RuntimeException("x", java.net.SocketTimeoutException("timeout")))
        assertTrue(m, m.contains("ne répond pas"))
    }

    @Test
    fun codeHttpDeRetrofit() {
        val e = HttpException(Response.error<Any>(403, "".toResponseBody(null)))
        assertEquals(403, MessageErreur.codeHttp(e))
        assertTrue(MessageErreur.pour(e).contains("403"))
    }

    @Test
    fun codeHttpDansLeMessageSansRecopierLAdresse() {
        val m = MessageErreur.pour(Exception("HTTP 404 for http://portail.exemple/portal.php?mac=00:1A:79:12:34:56"))
        assertTrue(m, m.contains("404"))
        assertFalse(m, m.contains("portail.exemple"))
        assertFalse(m, m.contains("00:1A"))
    }

    @Test
    fun reponseIllisible() {
        val e = JsonSyntaxException(MalformedJsonException("Use JsonReader.setLenient(true) to accept malformed JSON"))
        assertTrue(MessageErreur.pour(e).contains("illisible"))
    }

    @Test
    fun messageFrancaisDeLAppliGarde() {
        assertEquals(
            "Adresse MAC manquante pour ce compte Stalker",
            MessageErreur.pour(IllegalStateException("Adresse MAC manquante pour ce compte Stalker"))
        )
    }

    @Test
    fun messagesAnglaisDeLAppliTraduits() {
        assertFalse(MessageErreur.pour(Exception("Handshake failed: No token")).contains("Handshake"))
        assertFalse(MessageErreur.pour(Exception("Failed after 3 attempts")).contains("Failed"))
        assertTrue(MessageErreur.pour(Exception("Parsing failed")).contains("illisible"))
    }

    @Test
    fun adresseAvecIdentifiantsJamaisRecopiee() {
        val m = MessageErreur.pour(Exception("Unable to open http://serveur:8080/live/bob/secret/1.ts"))
        assertFalse(m, m.contains("secret"))
        assertFalse(m, m.contains("bob"))
    }

    @Test
    fun annulationReconnue() {
        assertTrue(MessageErreur.estAnnulation(CancellationException("écran quitté")))
        assertFalse(MessageErreur.estAnnulation(java.io.IOException("x")))
        assertFalse(MessageErreur.estAnnulation(null))
    }

    @Test
    fun delaiDeWithTimeoutNEstPasUneAnnulation() {
        val e = runBlocking {
            try {
                withTimeout(10) { delay(1_000) }
                null
            } catch (t: TimeoutCancellationException) {
                t
            }
        }
        assertNotNull(e)
        assertFalse(MessageErreur.estAnnulation(e))
        assertTrue(MessageErreur.pour(e).contains("ne répond pas"))
    }

    @Test
    fun erreursDeLecture() {
        assertTrue(
            MessageErreur.lecture(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, null).contains("non pris en charge")
        )
        assertTrue(MessageErreur.lecture(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 401).contains("Identifiants refusés"))
        assertTrue(MessageErreur.lecture(123456, null).contains("123456"))
    }

    @Test
    fun jamaisVideEtToujoursUnePhrase() {
        val erreurs = listOf(
            null, Exception(), RuntimeException(""), OutOfMemoryError(), java.io.EOFException(),
            SecurityException("x"), java.net.ConnectException("refused")
        )
        for (e in erreurs) {
            val m = MessageErreur.pour(e)
            assertTrue(m.isNotBlank())
            assertTrue(m, m.endsWith("."))
        }
    }
}
