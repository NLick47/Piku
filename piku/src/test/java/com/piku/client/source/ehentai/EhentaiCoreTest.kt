package com.piku.client.source.ehentai

import com.piku.client.core.network.http.PikuJson
import com.piku.client.core.network.http.RequestPacer
import com.piku.client.core.network.session.PersistentCookieJar
import com.piku.client.core.network.session.SessionMonitor
import com.piku.client.source.ehentai.data.link.parseEhLink
import com.piku.client.source.ehentai.data.remote.EhApi
import com.piku.client.source.ehentai.data.remote.EhArchiveParser
import com.piku.client.source.ehentai.data.remote.EhCookieJar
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
    fun siteUrlAndLinkParsing() {
        assertEquals("https://s.exhentai.org/api.php", EhSite.EXHENTAI.apiUrl)
        assertEquals("https://exhentai.org", EhSite.EXHENTAI.origin)
        assertTrue(EhUrl.gallery(EhSite.EXHENTAI, 100, "aaaaaaaaaa").startsWith("https://exhentai.org/g/100/aaaaaaaaaa/"))
        assertTrue(EhUrl.search(EhSite.EXHENTAI, query = "abc").startsWith("https://exhentai.org/?f_search=abc"))
        assertEquals(
            "https://exhentai.org/s/bbbbbbbbbb/100-4?nl=abc",
            EhUrl.page(EhSite.EXHENTAI, 100, 3, "bbbbbbbbbb", "abc"),
        )

        val gallery = parseEhLink("https://exhentai.org/g/1234567/ABCDEF1234") as com.piku.client.core.source.SourceLink.Work
        assertEquals("abcdef1234", gallery.sourceKey)
        val page = parseEhLink("https://exhentai.org/s/0123456789/1234567-12") as com.piku.client.core.source.SourceLink.Work
        assertEquals("s:0123456789:12", page.sourceKey)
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


    @Test
    fun archiveParserReadsOptionsFundsAndDownloadLink() {
        val html = """
            <div id="db"><div><div>
              <form method="post" action="archiver.php">
                <input type="hidden" name="dltype" value="org">
                <div><input type="submit" value="Download Original Archive"></div>
              </form>
              <p><strong>12.3 MiB</strong></p>
              <div><strong>0</strong> GP</div>
              <p><a href="#" onclick="return do_hathdl('res')">H@H Archive</a></p>
              <p>5.2 MiB</p>
              <p>Free</p>
              <p>123 GP [1] &nbsp; 456 Credits [2]</p>
            </div></div></div>
        """.trimIndent()
        val options = EhArchiveParser.parseList(html)
        assertEquals(2, options.options.size)
        assertEquals("org", options.options[0].id)
        assertEquals("12.3 MiB", options.options[0].size)
        assertEquals("0", options.options[0].cost)
        assertFalse(options.options[0].isHAtH)
        assertEquals("res", options.options[1].id)
        assertTrue(options.options[1].isHAtH)
        assertEquals("123 GP · 456 Credits", options.funds)

        val continueHtml = """
            <div id="continue"><a href="https://e-hentai.org/archive/abc">Continue</a></div>
        """.trimIndent()
        assertEquals(
            "https://e-hentai.org/archive/abc?start=1",
            EhArchiveParser.parseDownloadUrl(continueHtml, EhSite.EHENTAI),
        )
        assertTrue(
            runCatching {
                EhArchiveParser.parseDownloadUrl(
                    "<p>You do not have enough funds to download this archive.</p>",
                    EhSite.EHENTAI,
                )
            }.exceptionOrNull() is com.piku.client.core.source.ArchiveExportError.InsufficientFunds,
        )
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
