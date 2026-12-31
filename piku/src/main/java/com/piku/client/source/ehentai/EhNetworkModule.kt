package com.piku.client.source.ehentai

import android.content.Context
import com.piku.client.core.network.session.FileCookieStore
import com.piku.client.core.network.session.PersistentCookieJar
import com.piku.client.core.network.session.SessionMonitor
import com.piku.client.source.ehentai.data.remote.EhConfig
import com.piku.client.source.ehentai.data.remote.EhCookieJar
import com.piku.client.source.ehentai.data.remote.EhSite
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import java.io.File
import java.net.CookieStore
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object EhNetworkModule {

    @Provides
    @Singleton
    @Named(EhConfig.CLIENT_NAME)
    fun provideEhCookieStore(@ApplicationContext context: Context): CookieStore =
        FileCookieStore(File(context.filesDir, EhConfig.PREFS_COOKIE_FILE))

    @Provides
    @Singleton
    fun provideEhCookieJar(
        @Named(EhConfig.CLIENT_NAME) store: CookieStore,
        sessionMonitor: SessionMonitor,
    ): EhCookieJar = EhCookieJar(PersistentCookieJar(store, sessionMonitor), store)

    @Provides
    @Singleton
    @Named(EhConfig.CLIENT_NAME)
    fun provideEhClient(
        base: OkHttpClient,
        cookieJar: EhCookieJar,
    ): OkHttpClient =
        base.newBuilder()
            .cookieJar(cookieJar)
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(EhConfig.REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(EhConfig.REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(EhConfig.REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .addInterceptor(EhRequestHeaders)
            .build()

    private object EhRequestHeaders : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val host = request.url.host
            val intendedReferer = request.header(EhConfig.REFERER_HEADER)
            val customUserAgent = request.header(EhConfig.USER_AGENT_HEADER)
            val defaultReferer = if (isExhentaiHost(host)) EhSite.EXHENTAI.rootUrl else EhSite.EHENTAI.rootUrl
            val referer = intendedReferer ?: defaultReferer
            val builder = request.newBuilder()
                .removeHeader(EhConfig.REFERER_HEADER)
                .removeHeader(EhConfig.USER_AGENT_HEADER)
                .header("User-Agent", customUserAgent ?: EhConfig.USER_AGENT)
                .header(
                    "Accept",
                    request.header("Accept")
                        ?: "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                )
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8,ja;q=0.7")
                .header("Referer", referer)
            val apiHost = host == "api.e-hentai.org" || host == "s.exhentai.org"
            if (apiHost && request.header("Origin") == null) {
                builder.header("Origin", defaultReferer.trimEnd('/'))
            }
            return chain.proceed(builder.build())
        }

        private fun isExhentaiHost(host: String): Boolean =
            host == EhSite.EXHENTAI.host || host.endsWith(".${EhSite.EXHENTAI.host}")
    }
}
