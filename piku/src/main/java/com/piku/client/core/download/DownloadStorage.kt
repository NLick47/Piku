package com.piku.client.core.download

import com.piku.client.core.model.WorkKey
import java.io.File

class DownloadStorage(private val root: File) {

    fun workDir(key: WorkKey): File =
        File(File(root, key.source.name), sanitize(key.workId))

    fun file(key: WorkKey, fileName: String): File = File(workDir(key), fileName)

    fun tempFile(key: WorkKey, ordinal: Int): File =
        File(workDir(key), "%04d.part".format(ordinal))

    fun finalFile(key: WorkKey, ordinal: Int, extension: String): File =
        File(workDir(key), "%04d.%s".format(ordinal, extension))

    fun uri(file: File): String = file.toURI().toString()

    fun deleteWork(key: WorkKey) {
        workDir(key).deleteRecursively()
    }

    private fun sanitize(value: String): String =
        value.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
