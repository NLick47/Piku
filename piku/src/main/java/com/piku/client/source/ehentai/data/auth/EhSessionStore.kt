package com.piku.client.source.ehentai.data.auth

import android.content.Context
import com.piku.client.source.ehentai.data.remote.EhConfig
import com.piku.client.source.ehentai.data.remote.EhSite
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EhSessionStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(EhConfig.PREFS_SETTINGS_FILE, Context.MODE_PRIVATE)

    private val _site = MutableStateFlow(
        EhSite.fromKey(prefs.getString(KEY_SITE, null)) ?: EhSite.EHENTAI,
    )
    val site: StateFlow<EhSite> = _site.asStateFlow()

    fun username(): String? = prefs.getString(KEY_USERNAME, null)

    fun avatarUrl(): String? = prefs.getString(KEY_AVATAR, null)

    fun setUsername(value: String?) {
        prefs.edit().apply {
            if (value == null) remove(KEY_USERNAME) else putString(KEY_USERNAME, value)
        }.apply()
    }

    fun setAvatarUrl(value: String?) {
        prefs.edit().apply {
            if (value == null) remove(KEY_AVATAR) else putString(KEY_AVATAR, value)
        }.apply()
    }

    fun setSite(value: EhSite) {
        prefs.edit().putString(KEY_SITE, value.key).apply()
        _site.value = value
    }

    private companion object {
        const val KEY_SITE = "site"
        const val KEY_USERNAME = "username"
        const val KEY_AVATAR = "avatar"
    }
}
