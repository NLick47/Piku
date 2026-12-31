package com.piku.client.core.network.image

import com.piku.client.core.model.ImageRouteMode
import com.piku.client.core.network.http.FakeCall
import com.piku.client.core.network.http.FakeChain
import com.piku.client.core.network.http.NetworkRuntime
import com.piku.client.core.network.http.okResponse
import com.piku.client.core.storage.prefs.InMemorySharedPreferences
import com.piku.client.core.storage.prefs.SettingsRepository
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class EhentaiImageRouteTest {

    private var now = 1_000_000L
    private val runtime = NetworkRuntime(now = { now }, monotonicNow = { now }, sleeper = {})
    private val prefs = InMemorySharedPreferences()
    private val settings = SettingsRepository(InMemorySharedPreferences())
    private val controller = ImageRouteController(settings, prefs, runtime)

    @Test
    fun relayRewritesDynamicHathHostAndNonStandardPortToRelay443() {
        assertSame(ImageUpstream.EHENTAI, ImageUpstream.of("node.hath.network"))
        assertNull(ImageUpstream.of("evil-hath.network"))
        assertSame(
            ImageUpstream.EHENTAI,
            ImageUpstream.of("https://s.exhentai.org/w/02/915/x.webp".toHttpUrl()),
        )
        assertNull(ImageUpstream.of("https://s.exhentai.org/api.php".toHttpUrl()))
        settings.setImageRouteMode(ImageRouteMode.RELAY)
        val request = Request.Builder().url("https://abc.hath.network:9527/h/x/file.webp").build()
        val chain = FakeChain(request, FakeCall(request), listOf(okResponse(request)))

        ImageRelayInterceptor(ImageRouteController(settings, prefs, runtime)).intercept(chain)

        val sent = chain.proceeded.single()
        assertEquals("pic-relay.cyou", sent.url.host)
        assertEquals(443, sent.url.port)
        assertEquals("/ehimg/abc.hath.network/9527/h/x/file.webp", sent.url.encodedPath)
    }

    @Test
    fun directFailureFallsBackToRelayAndPersistsSeparatelyFromOtherUpstreams() {
        val request = Request.Builder().url("https://ehgt.org/w/02/915/x.webp").build()
        val chain = FakeChain(
            request,
            FakeCall(request),
            listOf(IOException("tls reset"), okResponse(request)),
        )

        ImageRelayInterceptor(controller).intercept(chain)

        assertEquals(listOf(ImageUpstream.EHENTAI.host, "pic-relay.cyou"), chain.hosts)
        assertEquals("/ehimg/ehgt.org/443/w/02/915/x.webp", chain.proceeded.last().url.encodedPath)
        assertTrue(controller.useRelay(ImageUpstream.EHENTAI))

        val restored = ImageRouteController(settings, prefs, runtime)
        assertTrue(restored.useRelay(ImageUpstream.EHENTAI))
        assertFalse(restored.useRelay(ImageUpstream.PIXIV))
        assertFalse(restored.useRelay(ImageUpstream.POIPIKU))
    }

    @Test
    fun blockedRelayCooldownSurvivesRestart() {
        now = 100_000L
        controller.markRelayBlocked(ImageUpstream.EHENTAI)
        assertFalse(controller.canTryRelay(ImageUpstream.EHENTAI))

        val restored = ImageRouteController(settings, prefs, runtime)
        assertFalse("重启后冷却仍有效", restored.canTryRelay(ImageUpstream.EHENTAI))
        assertFalse(restored.useRelay(ImageUpstream.EHENTAI))

        now += 10 * 60_000L + 1
        restored.markDirectFailed(ImageUpstream.EHENTAI)
        assertTrue("冷却结束后直连失败可再尝试中转", restored.useRelay(ImageUpstream.EHENTAI))
    }


    @Test
    fun relayUpstreamFailureIsReturnedForThisNodeWithoutTryingDirect() {
        settings.setImageRouteMode(ImageRouteMode.RELAY)
        val request = Request.Builder().url("https://abc.hath.network:9527/h/x/file.webp").build()
        val chain = FakeChain(request, FakeCall(request), listOf(okResponse(request, 502)))

        val response = ImageRelayInterceptor(controller).intercept(chain)

        assertEquals(502, response.code)
        assertEquals(listOf("pic-relay.cyou"), chain.hosts)
    }

    @Test
    fun probeUsesThumbnailHostDirectlyAndEncodesItForRelay() {
        val calls = mutableListOf<Request>()
        val probe = ImageRouteProbe(
            client = object : Call.Factory {
                override fun newCall(request: Request): Call {
                    calls += request
                    return FakeCall(request, executeResult = { okResponse(request, 200) })
                }
            },
            controller = controller,
            runtime = runtime,
        )

        probe.probe(ImageUpstream.EHENTAI, relayHost = null)
        assertEquals("ehgt.org", calls[0].url.host)
        assertEquals("/g/blank.gif", calls[0].url.encodedPath)
        assertEquals("HEAD", calls[0].method)

        probe.probe(ImageUpstream.EHENTAI, relayHost = "pic-relay.cyou")
        assertEquals("pic-relay.cyou", calls[1].url.host)
        assertEquals(443, calls[1].url.port)
        assertEquals("/ehimg/ehgt.org/443/g/blank.gif", calls[1].url.encodedPath)
    }
}
