package com.piku.client.source.ehentai

import com.piku.client.core.source.ContentSource
import com.piku.client.core.source.SourceAuth
import com.piku.client.core.source.SourceLinkParser
import com.piku.client.core.source.SourceSearch
import com.piku.client.core.ui.drawer.SourceDrawerPlugin
import com.piku.client.source.ehentai.data.auth.EhAuth
import com.piku.client.source.ehentai.data.link.EhLinkParser
import com.piku.client.source.ehentai.data.source.EhContentSource
import com.piku.client.source.ehentai.data.source.EhSearchSource
import com.piku.client.source.ehentai.ui.drawer.EhDrawerPlugin
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
object EhSourceModule {

    @Provides
    @IntoSet
    fun ehContentSource(impl: EhContentSource): ContentSource = impl

    @Provides
    @IntoSet
    fun ehSearchSource(impl: EhSearchSource): SourceSearch = impl

    @Provides
    @IntoSet
    fun ehLinkParser(impl: EhLinkParser): SourceLinkParser = impl

    @Provides
    @IntoSet
    fun ehAuth(impl: EhAuth): SourceAuth = impl

    @Provides
    @IntoSet
    fun ehDrawerPlugin(impl: EhDrawerPlugin): SourceDrawerPlugin = impl
}
