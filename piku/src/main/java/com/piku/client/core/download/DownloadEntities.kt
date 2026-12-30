package com.piku.client.core.download

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "work_downloads",
    primaryKeys = ["source", "workId"],
    indices = [Index("updatedAt")],
)
data class DownloadEntity(
    val source: String,
    val workId: String,
    val authorId: Long,
    val authorName: String,
    val authorAvatarUrl: String?,
    val categoryCd: Int,
    val categoryName: String,
    val title: String,
    val thumbnailUrl: String,
    val imageCount: Int,
    val r18: Boolean,
    val isManga: Boolean,
    val sourceKey: String,
    val status: String,
    val pageCount: Int,
    val donePages: Int,
    val failedPages: Int,
    val bytes: Long,
    val coverFileName: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val error: String?,
)

@Entity(
    tableName = "download_pages",
    primaryKeys = ["source", "workId", "ordinal"],
)
data class DownloadPageEntity(
    val source: String,
    val workId: String,
    val ordinal: Int,
    val fileName: String,
    val width: Int,
    val height: Int,
    val bytes: Long,
)
