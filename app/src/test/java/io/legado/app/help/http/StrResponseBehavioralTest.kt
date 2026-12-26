package io.legado.app.help.http

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StrResponseBehavioralTest {

    @Test
    fun `string constructor accepts valid URL and falls back to localhost for malformed URL`() {
        val valid = StrResponse("https://example.com/page", "ok")
        assertEquals("https://example.com/page", valid.url())
        assertEquals("https://example.com/page", valid.url)
        assertEquals("ok", valid.body())
        assertEquals(200, valid.code())
        assertEquals("OK", valid.message())
        assertTrue(valid.isSuccessful())
        assertNull(valid.errorBody())

        val fallback = StrResponse("not a valid url", "fallback")
        assertEquals("http://localhost/", fallback.url())
        assertEquals("fallback", fallback.body())
    }

    @Test
    fun `redirect networkResponse URL headers callTime and errorBody are preserved`() {
        val initialReq = Request.Builder().url("https://example.com/start").build()
        val finalReq = Request.Builder().url("https://example.com/final").build()
        val networkResp = Response.Builder()
            .request(finalReq)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .build()
        val raw = Response.Builder()
            .request(initialReq)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("X-Test", "yes")
            .networkResponse(networkResp)
            .build()
        val resp = StrResponse(raw, "body")
        resp.putCallTime(123)
        assertEquals("https://example.com/final", resp.url())
        assertEquals(123, resp.callTime())
        assertEquals("yes", resp.headers()["X-Test"])
        assertSame(raw, resp.raw())
        assertTrue(resp.toString().contains("200"))

        val errBody = "boom".toResponseBody("text/plain".toMediaType())
        val errRaw = Response.Builder()
            .request(initialReq)
            .protocol(Protocol.HTTP_1_1)
            .code(500)
            .message("ERR")
            .build()
        val errResp = StrResponse(errRaw, errBody)
        assertFalse(errResp.isSuccessful())
        assertSame(errBody, errResp.errorBody())
        assertNull(errResp.body())
    }
}
