package be.sebo.besoplayer.data.remote

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Infos de compte Xtream (06/12/2026) : connexions max/en cours, essai, création, formats.
 */
class XtreamUserInfoTest {

    @Test
    fun `le bloc user_info lit connexions max, essai, expiration et formats`() {
        val json = """
            {"user_info":{"username":"u","password":"p","auth":1,"status":"Active",
            "exp_date":"1767225600","is_trial":"0","active_cons":"2","max_connections":"3",
            "created_at":"1700000000","allowed_output_formats":["m3u8","ts"]},
            "server_info":{"url":"host","port":"8080","https_port":"8443","server_protocol":"http"}}
        """.trimIndent()

        val r = Gson().fromJson(json, XtreamAuthResponse::class.java)
        val u = r.user_info!!
        assertEquals(1, u.auth)
        assertEquals("Active", u.status)
        assertEquals("1767225600", u.exp_date)
        assertEquals("0", u.isTrial)
        assertEquals("2", u.activeCons)
        assertEquals("3", u.maxConnections)
        assertEquals("1700000000", u.createdAt)
        assertEquals(listOf("m3u8", "ts"), u.allowedOutputFormats)
        assertEquals("8443", r.server_info!!.httpsPort)
        assertEquals("http", r.server_info!!.serverProtocol)
    }

    @Test
    fun `user_info minimal reste lisible (champs enrichis nuls)`() {
        val json = """{"user_info":{"auth":1,"status":"Active","exp_date":"0"}}"""
        val u = Gson().fromJson(json, XtreamAuthResponse::class.java).user_info!!
        assertEquals(1, u.auth)
        assertEquals(null, u.maxConnections)
        assertEquals(null, u.allowedOutputFormats)
    }
}
