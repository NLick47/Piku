package com.piku.client.core.storage.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImageSaver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
) {

    suspend fun save(url: String, baseName: String): Uri {
        val bytes = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body.bytes()
            }
        }
        val extension = url.substringAfterLast('.', "")
            .lowercase()
            .takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) }
        val mime = mimeFor(extension ?: "jpg")
        val displayName = "$baseName.${extension ?: "jpg"}"
        return writeToGallery(displayName, mime) { output -> output.write(bytes) }
    }

    suspend fun saveFile(file: File, baseName: String): Uri = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() <= 0L) throw IOException("empty image file")
        val extension = file.extension.lowercase()
            .takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) } ?: "jpg"
        val displayName = "$baseName.$extension"
        writeToGallery(displayName, mimeFor(extension)) { output ->
            file.inputStream().use { input -> input.copyTo(output) }
        }
    }

    private suspend fun writeToGallery(
        displayName: String,
        mime: String,
        write: (OutputStream) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Piku")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore insert failed")
        try {
            resolver.openOutputStream(uri)?.use(write)
                ?: throw IOException("open output stream failed")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private fun mimeFor(extension: String): String = when (extension.lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "avif" -> "image/avif"
        "bmp" -> "image/bmp"
        else -> "image/jpeg"
    }
}
