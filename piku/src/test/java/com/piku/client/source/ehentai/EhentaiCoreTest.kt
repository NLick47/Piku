package com.piku.client.source.ehentai

import com.piku.client.core.model.AppError
import com.piku.client.core.network.http.PikuJson
import com.piku.client.core.network.http.RequestPacer
import com.piku.client.core.network.session.PersistentCookieJar
import com.piku.client.core.network.session.SessionMonitor
import com.piku.client.source.ehentai.data.auth.EhLoginParser
import com.piku.client.source.ehentai.data.auth.EhProfileParser
import com.piku.client.source.ehentai.data.link.parseEhLink
import com.piku.client.source.ehentai.data.remote.EhApi
import com.piku.client.source.ehentai.data.remote.EhCookieJar
import com.piku.client.source.ehentai.data.remote.EhDetailParser
import com.piku.client.source.ehentai.data.remote.EhHtml
import com.piku.client.source.ehentai.data.remote.EhListParser
import com.piku.client.source.ehentai.data.remote.EhPageParser
import com.piku.client.source.ehentai.data.remote.EhSite
import com.piku.client.source.ehentai.data.remote.EhUrl
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.CookieStore
import java.net.HttpCookie
import java.net.URI

class EhentaiCoreTest {

    private fun resource(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("ehentai/$name")).readText()

    private inline fun <reified T : Throwable> assertThrowsAppError(block: () -> Unit) {
        val thrown = runCatching(block).exceptionOrNull()
        assertTrue("expected ${T::class.simpleName}, got $thrown", thrown is T)
    }

    @Test
    fun listParserReadsRowsCursorAndNormalizesExhentaiThumbnails() {
        val page = EhListParser.parse(resource("list_search.html"))
        assertEquals("Found about 1,234 results.", page.totalText)
        assertEquals(2, page.items.size)
        val first = page.items[0]
        assertEquals(100L, first.gid)
        assertEquals("aaaaaaaaaa", first.token)
        assertEquals("Sample Gallery & Test", first.title)
        assertEquals("Doujinshi", first.category)
        assertEquals("https://ehgt.org/w/01/001/sample-a.webp", first.thumb)
        assertEquals("uploader_one", first.uploader)
        assertEquals(4, first.pages)
        assertEquals("999", page.nextCursor)
        assertEquals(
            "https://s.exhentai.org/w/02/915/x.webp",
            EhListParser.normalizeThumb("//s.exhentai.org/w/02/915/x.webp"),
        )
    }

    @Test
    fun detailParserReadsMetadataTagsAndPreviewChunks() {
        val detail = EhDetailParser.parse(resource("detail.html"), 100L)
        assertEquals("Sample Gallery Title", detail.title)
        assertEquals("sample_user", detail.uploader)
        assertEquals("Doujinshi", detail.category)
        assertEquals(25, detail.pages)
        assertEquals(42, detail.favorited)
        assertEquals(4.45f, detail.rating, 0.001f)
        assertEquals(listOf("female:big ass", "female:glasses", "artist:someone"), detail.tags)
        assertEquals(listOf("abcd000001", "abcd000002"), detail.previews.map { it.pageToken })

        val next = EhDetailParser.parsePreviews(resource("detail_previews_next.html"), 100L)
        assertEquals(listOf(20, 21), next.map { it.position })
        assertEquals(listOf("abcd000021", "abcd000022"), next.map { it.pageToken })
    }

    @Test
    fun pageParserExtractsImageUrlTokensAndQuota() {
        val data = EhPageParser.parseHtml(resource("page.html"))
        assertEquals(
            "https://node.hath.network:30003/h/abc-1280-1873-wbp/keystamp=1;fileindex=2;xres=1280/file.webp",
            data.imageUrl,
        )
        assertEquals("52886-499610", data.nlToken)
        assertEquals("dblevw7api2", data.showKey)
        assertEquals(1280, data.width)
        assertEquals(1873, data.height)
        assertEquals("https://e-hentai.org/fullimg/100/1/key/file.jpg", data.originalUrl)

        val i3 = """<a><img id="img" src="https://node.hath.network:1/h/x.webp" style="height:10px;width:20px" onerror="this.onerror=null; nl('abc-123')"/></a>"""
        val i6 = """<div><a href="#" id="loadfail" onclick="return nl('def-456')">Reload broken image</a><a href="https://e-hentai.org/fullimg/100/2/key/file.jpg">Download original</a></div>"""
        val showpage = EhPageParser.parseShowpageFragment(i3, i6, width = 20, height = 10)!!
        assertEquals("https://node.hath.network:1/h/x.webp", showpage.imageUrl)
        assertEquals("def-456", showpage.nlToken)
        assertEquals("https://e-hentai.org/fullimg/100/2/key/file.jpg", showpage.originalUrl)
        assertEquals("abc-123", EhPageParser.parseShowpageFragment(i3, width = 20, height = 10)!!.nlToken)
        assertTrue(EhPageParser.isQuotaUrl("https://ehgt.org/g/509.gif"))
        assertFalse(EhPageParser.isQuotaUrl("https://node.hath.network/h/509.gif.other/file.webp"))
    }

    @Test
    fun showpageResponseReadsNlTokenAndOriginalFromI6() {
        val api = EhApi(OkHttpClient(), PikuJson, RequestPacer())
        val response = """
            {
              "i3": "<a href=\"https://e-hentai.org/s/next/100-2\"><img id=\"img\" src=\"https://node.hath.network:20001/h/a.webp\" style=\"height:10px;width:20px\"/></a>",
              "i6": "<div><a href=\"#\" id=\"loadfail\" onclick=\"return nl('52086-499614')\">Reload broken image</a><a href=\"https://e-hentai.org/fullimg/100/1/key/a.jpg\">Download original</a></div>",
              "x": "1280",
              "y": "1873"
            }
        """.trimIndent()

        val page = api.parseShowpageResponse(response)!!
        assertEquals("https://node.hath.network:20001/h/a.webp", page.imageUrl)
        assertEquals("52086-499614", page.nlToken)
        assertEquals("https://e-hentai.org/fullimg/100/1/key/a.jpg", page.originalUrl)
        assertEquals(1280, page.width)
        assertEquals(1873, page.height)
    }

    @Test
    fun errorPagesAreClassifiedWithoutLosingLoginGate() {
        assertThrowsAppError<AppError.ChallengeRequired> {
            EhHtml.checkErrors("<title>Just a moment...</title>")
        }
        assertThrowsAppError<AppError.IpBanned> {
            EhHtml.checkErrors("Your IP address has been temporarily banned for excessive pageloads")
        }
        assertThrowsAppError<AppError.Unavailable> {
            EhHtml.checkErrors("This gallery has been removed or is unavailable.")
        }
        assertThrowsAppError<AppError.LoginRequired> {
            EhHtml.checkErrors("This page requires you to log on.", "https://e-hentai.org/bounce_login.php")
        }
        assertThrowsAppError<AppError.LoginRequired> {
            EhHtml.checkErrors("<html><body>Sad Panda</body></html>")
        }
    }

    @Test
    fun gdataParserToleratesStringNumbersAndErrorEntries() {
        val api = EhApi(OkHttpClient(), PikuJson, RequestPacer())
        val metas = api.parseGdata(
            """
            {"gmetadata":[
              {"gid":100,"token":"aaaaaaaaaa","title":"Sample","title_jpn":"","category":"Doujinshi",
               "thumb":"https://ehgt.org/t/1.webp","uploader":"up","posted":"1700000000","filecount":"25",
               "filesize":123456,"rating":"4.45","tags":["female:big ass","language:chinese"]},
              {"gid":101,"error":"Key missing, or incorrect key provided."}
            ]}
            """.trimIndent(),
        )
        assertEquals(1, metas.size)
        assertEquals(25, metas[0].pages)
        assertEquals(4.45f, metas[0].rating, 0.001f)
        assertEquals(listOf("female:big ass", "language:chinese"), metas[0].tags)
    }

    @Test
    fun siteAndLoginProtocolParsing() {
        assertEquals("https://s.exhentai.org/api.php", EhSite.EXHENTAI.apiUrl)
        assertEquals("https://exhentai.org", EhSite.EXHENTAI.origin)
        assertTrue(EhUrl.gallery(EhSite.EXHENTAI, 100, "aaaaaaaaaa").startsWith("https://exhentai.org/g/100/aaaaaaaaaa/"))
        assertTrue(EhUrl.search(EhSite.EXHENTAI, query = "abc").startsWith("https://exhentai.org/?f_search=abc"))
        assertEquals(
            "https://exhentai.org/s/bbbbbbbbbb/100-4?nl=abc",
            EhUrl.page(EhSite.EXHENTAI, 100, 3, "bbbbbbbbbb", "abc"),
        )

        assertEquals(
            "sample_user",
            EhLoginParser.parseHomeUsername(
                """Logged in as: <a href="https://forums.e-hentai.org/index.php?showuser=1">sample_user</a>""",
            ),
        )
        assertTrue(EhLoginParser.isChallenge("challenge", "<html></html>"))
        assertTrue(EhLoginParser.isChallenge(null, "<title>Just a moment...</title>"))
        assertFalse(EhLoginParser.isChallenge(null, "<html>ok</html>"))

        val gallery = parseEhLink("https://exhentai.org/g/1234567/ABCDEF1234") as com.piku.client.core.source.SourceLink.Work
        assertEquals("abcdef1234", gallery.sourceKey)
        val page = parseEhLink("https://exhentai.org/s/0123456789/1234567-12") as com.piku.client.core.source.SourceLink.Work
        assertEquals("s:0123456789:12", page.sourceKey)
    }

    @Test
    fun profileParserReadsForumsDisplayNameAndAvatar() {
        val home = """<div id="userlinks"><a href="index.php?showuser=12345">My Profile</a></div>"""
        assertEquals(
            "https://forums.e-hentai.org/index.php?showuser=12345",
            EhProfileParser.parseProfileUrl(home),
        )
        val profile = EhProfileParser.parseProfile(
            """<div class="row1"><div>sample_user</div><div><img src="/ehgt/jdk_180.png"></div></div>""",
        )
        assertEquals("sample_user", profile?.displayName)
        assertEquals("https://forums.e-hentai.org/ehgt/jdk_180.png", profile?.avatarUrl)
    }

    @Test
    fun cookieImportAndForumResponseMirrorIdentityToExhentai() {
        val store = MemoryCookieStore()
        val jar = EhCookieJar(PersistentCookieJar(store, SessionMonitor()), store)
        val forumUrl = "https://forums.e-hentai.org/index.php".toHttpUrl()
        jar.saveFromResponse(
            forumUrl,
            listOf(
                Cookie.Builder().name("ipb_member_id").value("42").domain("forums.e-hentai.org").path("/").build(),
                Cookie.Builder().name("ipb_pass_hash").value("hash").domain("forums.e-hentai.org").path("/").build(),
            ),
        )
        assertTrue(jar.hasIdentity())
        assertTrue(jar.loadForRequest("https://exhentai.org/".toHttpUrl()).any { it.name == "ipb_member_id" && it.value == "42" })
        assertTrue(jar.loadForRequest("https://e-hentai.org/".toHttpUrl()).any { it.name == "nw" })

        jar.clear()
        assertFalse(jar.hasIdentity())
        assertTrue(
            jar.importCookies(
                "Cookie: ipb_member_id=7; ipb_pass_hash=abc; igneous=tok; path=/; HttpOnly",
            ),
        )
        val exCookies = jar.loadForRequest("https://exhentai.org/".toHttpUrl()).associate { it.name to it.value }
        assertEquals("7", exCookies["ipb_member_id"])
        assertEquals("abc", exCookies["ipb_pass_hash"])
        assertEquals("tok", exCookies["igneous"])
        assertFalse(jar.loadForRequest("https://e-hentai.org/".toHttpUrl()).any { it.name == "igneous" })

        val json = EhCookieJar.parseCookieInput("""{"ipb_member_id":"9","ipb_pass_hash":"xyz"}""")
        assertEquals("9", json["ipb_member_id"])
        assertEquals("xyz", json["ipb_pass_hash"])
        val lines = EhCookieJar.parseCookieInput("ipb_member_id: 11\nipb_pass_hash: h2\nigneous: tok2")
        assertEquals("11", lines["ipb_member_id"])
        assertEquals("h2", lines["ipb_pass_hash"])
        assertEquals("tok2", lines["igneous"])

        jar.clear()
        assertFalse(jar.importCookies("igneous=only"))
        assertFalse(jar.hasIdentity())
    }

    private class MemoryCookieStore : CookieStore {
        private val items = mutableListOf<HttpCookie>()

        override fun add(uri: URI?, cookie: HttpCookie) {
            items.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
            items += cookie
        }

        override fun get(uri: URI?): List<HttpCookie> {
            val host = uri?.host ?: return emptyList()
            return items.filter { cookie ->
                val domain = cookie.domain?.removePrefix(".")
                domain != null && (host == domain || host.endsWith(".$domain")) &&
                    (uri.path ?: "/").startsWith(cookie.path ?: "/")
            }
        }

        override fun getCookies(): List<HttpCookie> = items.toList()

        override fun getURIs(): List<URI> = emptyList()

        override fun remove(uri: URI?, cookie: HttpCookie): Boolean =
            items.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }

        override fun removeAll(): Boolean {
            val had = items.isNotEmpty()
            items.clear()
            return had
        }
    }
}
