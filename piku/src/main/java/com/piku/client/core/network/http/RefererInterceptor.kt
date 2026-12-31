package com.piku.client.core.network.http

import com.piku.client.core.network.image.ImageUpstream
import okhttp3.Interceptor
import okhttp3.Response

class RefererInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val upstreamReferer = ImageUpstream.of(request.url)?.referer
        val referer = upstreamReferer ?: request.url.newBuilder()
            .query(null)
            .fragment(null)
            .build()
            .toString()
        return chain.proceed(
            request.newBuilder()
                .header("Referer", referer)
                .build()
        )
    }
}
