package com.piku.client.core.storage.prefs

import android.content.SharedPreferences
import android.util.Log
import com.piku.client.core.model.WorkSource
import com.piku.client.core.network.http.PikuJson
import kotlinx.serialization.encodeToString
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SearchFilterMemoryStore @Inject constructor(
    private val prefs: SharedPreferences,
) {
    private val cache = mutableMapOf<String, Map<String, String>>()

    var enabled: Boolean = prefs.getBoolean(KEY_ENABLED, false)
        private set

    init {
        prefs.all.keys.filter { it.startsWith(KEY_PREFIX) }.forEach { key ->
            runCatching {
                PikuJson.decodeFromString<Map<String, String>>(prefs.getString(key, null).orEmpty())
            }.getOrNull()?.let { cache[key.removePrefix(KEY_PREFIX)] = it }
        }
        Log.d(TAG, "memory init enabled=$enabled keys=${cache.keys} size=${cache.size}")
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        if (!value) {
            val editor = prefs.edit()
            prefs.all.keys.filter { it.startsWith(KEY_PREFIX) }.forEach { editor.remove(it) }
            editor.apply()
            cache.clear()
        }
        Log.d(TAG, "setEnabled value=$value cacheKeys=${cache.keys}")
    }

    fun read(source: WorkSource, account: String?): Map<String, String>? {
        if (!enabled) return null
        val value = cache[memoryKey(source, account)]
        Log.d(TAG, "read source=${source.name} account=$account hit=${value != null} value=$value")
        return value
    }

    fun save(source: WorkSource, account: String?, filters: Map<String, String>) {
        if (!enabled) return
        val json = PikuJson.encodeToString(filters)
        val key = memoryKey(source, account)
        prefs.edit().putString(key, json).apply()
        cache[key] = filters
        Log.d(TAG, "save source=${source.name} account=$account filters=$filters")
    }

    fun getLayout(source: WorkSource): Boolean =
        prefs.getBoolean(KEY_LAYOUT_PREFIX + source.name, false)

    fun setLayout(source: WorkSource, seamless: Boolean) {
        prefs.edit().putBoolean(KEY_LAYOUT_PREFIX + source.name, seamless).apply()
        Log.d(TAG, "setLayout source=${source.name} seamless=$seamless")
    }

    fun clear(source: WorkSource, account: String?) {
        val key = memoryKey(source, account)
        prefs.edit().remove(key).apply()
        cache.remove(key)
        Log.d(TAG, "clear source=${source.name} account=$account")
    }

    private fun memoryKey(source: WorkSource, account: String?) =
        KEY_PREFIX + source.name + "_" + (account?.ifBlank { null } ?: "anon")

    private companion object {
        const val TAG = "PikuDiag"
        const val KEY_ENABLED = "search_filter_memory_enabled"
        const val KEY_PREFIX = "search_filter_memory_"
        const val KEY_LAYOUT_PREFIX = "search_layout_seamless_"
    }
}
