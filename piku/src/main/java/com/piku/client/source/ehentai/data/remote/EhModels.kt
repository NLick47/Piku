package com.piku.client.source.ehentai.data.remote

data class EhListItem(
    val gid: Long,
    val token: String,
    val title: String = "",
    val category: String = "",
    val thumb: String = "",
    val uploader: String = "",
    val pages: Int = 0,
    val postedText: String = "",
)

data class EhListPage(
    val items: List<EhListItem>,
    val nextCursor: String?,
    val totalText: String? = null,
)

data class EhGalleryMeta(
    val gid: Long,
    val token: String,
    val title: String,
    val titleJpn: String,
    val category: String,
    val thumb: String,
    val uploader: String,
    val posted: Long,
    val pages: Int,
    val filesize: Long,
    val rating: Float,
    val tags: List<String>,
)

data class EhPreview(
    val position: Int,
    val pageToken: String,
)

data class EhDetail(
    val gid: Long,
    val title: String,
    val titleJpn: String,
    val uploader: String,
    val category: String,
    val posted: String,
    val language: String,
    val fileSize: String,
    val pages: Int,
    val favorited: Int,
    val rating: Float,
    val ratingCount: Int,
    val tags: List<String>,
    val previews: List<EhPreview>,
    val archiveUrl: String = "",
)

data class EhPageData(
    val imageUrl: String,
    val nlToken: String? = null,
    val showKey: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val originalUrl: String? = null,
)
