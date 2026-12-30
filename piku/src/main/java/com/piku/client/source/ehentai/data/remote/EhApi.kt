package com.piku.client.source.ehentai.data.remote

import com.piku.client.core.model.AppError
import com.piku.client.core.model.WorkSource
import com.piku.client.core.network.http.RequestPacer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class EhApi @Inject constructor(
    @Named(EhConfig.CLIENT_NAME) private val client: OkHttpClient,
    private val json: Json,
    private val pacer: RequestPacer,
) {

    suspend fun gdata(pairs: List<Pair<Long, String>>, site: EhSite): List<EhGalleryMeta> {
        if (pairs.isEmpty()) return emptyList()
        val result = mutableListOf<EhGalleryMeta>()
        val batches = pairs.chunked(EhConfig.API_BATCH_SIZE)
        batches.forEachIndexed { batchIndex, batch ->
            if (batchIndex > 0 && batchIndex % EhConfig.API_PAUSE_EVERY == 0) {
                delay(EhConfig.API_PAUSE_MS)
            }
            val body = buildJsonObject {
                put("method", "gdata")
                put("gidlist", buildJsonArray {
                    batch.forEach { (gid, token) ->
                        addJsonArray {
                            add(gid)
                            add(token)
                        }
                    }
                })
                put("namespace", 1)
            }
            val response = postJson(body, site)
            result += parseGdata(response)
        }
        return result
    }

    suspend fun showpage(
        gid: Long,
        index: Int,
        imgKey: String,
        showKey: String,
        site: EhSite,
        userAgent: String? = null,
    ): EhPageData? {
        val body = buildJsonObject {
            put("method", "showpage")
            put("gid", gid)
            put("page", index + 1)
            put("imgkey", imgKey)
            put("showkey", showKey)
        }
        return parseShowpageResponse(postJson(body, site, userAgent))
    }

    internal fun parseShowpageResponse(text: String): EhPageData? {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        if (!root["error"].isNullish()) return null
        val i3 = root.str("i3")
        if (i3.isBlank()) return null
        val i6 = root.str("i6")
        val width = root.str("x").toIntOrNull() ?: 0
        val height = root.str("y").toIntOrNull() ?: 0
        return EhPageParser.parseShowpageFragment(i3, i6, width, height)
    }

    suspend fun gtoken(gid: Long, pageToken: String, page: Int, site: EhSite): String? {
        val body = buildJsonObject {
            put("method", "gtoken")
            put("pagelist", buildJsonArray {
                addJsonArray {
                    add(gid)
                    add(pageToken)
                    add(page)
                }
            })
        }
        val text = postJson(body, site)
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val list = root["tokenlist"] as? JsonArray ?: return null
        val first = list.firstOrNull() as? JsonObject ?: return null
        val token = first.str("token")
        return token.takeIf { it.matches(Regex("[0-9a-f]{10}")) }
    }

    private suspend fun postJson(body: JsonObject, site: EhSite, userAgent: String? = null): String = withContext(Dispatchers.IO) {
        try {
            pacer.await(WorkSource.EHENTAI, EhConfig.REQUEST_GAP_MS)
            val payload = body.toString().toRequestBody(JSON_MEDIA)
            val request = Request.Builder()
                .url(site.apiUrl)
                .post(payload)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Origin", site.origin)
                .header(EhConfig.REFERER_HEADER, site.rootUrl)
                .apply { if (userAgent != null) header(EhConfig.USER_AGENT_HEADER, userAgent) }
                .build()
            client.newCall(request).execute().use { response ->
                if (response.header("cf-mitigated") == "challenge") throw AppError.ChallengeRequired
                val text = response.body?.string().orEmpty()
                val lower = text.lowercase()
                if (lower.contains("just a moment...") || lower.contains("challenges.cloudflare.com")) {
                    throw AppError.ChallengeRequired
                }
                if (!response.isSuccessful) {
                    if (text.isBlank() && response.code in setOf(403, 503)) throw AppError.IpBanned
                    if (lower.contains("temporarily banned") || lower.contains("excessive pageloads")) {
                        throw AppError.IpBanned
                    }
                    throw AppError.Http(response.code)
                }
                if (text.isBlank()) {
                    throw if (site == EhSite.EXHENTAI) AppError.LoginRequired else AppError.IpBanned
                }
                if (lower.contains("temporarily banned") || lower.contains("excessive pageloads")) {
                    throw AppError.IpBanned
                }
                text
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppError) {
            throw e
        } catch (e: Exception) {
            throw AppError.Network
        }
    }

    internal fun parseGdata(text: String): List<EhGalleryMeta> {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw AppError.Parse
        val array = root["gmetadata"] as? JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            if (!obj["error"].isNullish()) return@mapNotNull null
            val gid = obj.str("gid").toLongOrNull() ?: return@mapNotNull null
            val token = obj.str("token")
            if (token.isBlank()) return@mapNotNull null
            val tags = (obj["tags"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.content }
                ?.map(EhHtml::unescape)
                .orEmpty()
            EhGalleryMeta(
                gid = gid,
                token = token,
                title = EhHtml.unescape(obj.str("title")),
                titleJpn = EhHtml.unescape(obj.str("title_jpn")),
                category = EhHtml.unescape(obj.str("category")),
                thumb = EhHtml.unescape(obj.str("thumb")),
                uploader = EhHtml.unescape(obj.str("uploader")),
                posted = obj.str("posted").toLongOrNull() ?: 0L,
                pages = obj.str("filecount").toIntOrNull() ?: 0,
                filesize = obj.str("filesize").toLongOrNull() ?: 0L,
                rating = obj.str("rating").toFloatOrNull() ?: 0f,
                tags = tags,
            )
        }
    }

    private fun JsonObject.str(name: String): String {
        val e = this[name] ?: return ""
        if (e is JsonNull) return ""
        return (e as? JsonPrimitive)?.content.orEmpty()
    }

    private fun kotlinx.serialization.json.JsonElement?.isNullish(): Boolean = this == null || this is JsonNull

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
