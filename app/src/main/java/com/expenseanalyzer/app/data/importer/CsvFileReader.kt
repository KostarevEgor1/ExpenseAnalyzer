package com.expenseanalyzer.app.data.importer

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException

internal enum class CsvFileError {
    UNSUPPORTED,
    UNREADABLE,
    EMPTY,
}

internal data class CsvFileInfo(
    val displayName: String?,
    val error: CsvFileError? = null,
)

internal class CsvFileReader(private val resolver: ContentResolver) {
    fun describe(uri: Uri): CsvFileInfo {
        val fallbackName = uri.lastPathSegment?.substringAfterLast('/')
        return readFromProvider {
            val name = resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
            } ?: fallbackName

            val extension = name?.substringAfterLast('.', "")
            val isCsv = extension.equals("csv", ignoreCase = true) ||
                (extension.isNullOrEmpty() && resolver.getType(uri) in CSV_MIME_TYPES)
            CsvFileInfo(name, if (isCsv) null else CsvFileError.UNSUPPORTED)
        } ?: CsvFileInfo(fallbackName, CsvFileError.UNREADABLE)
    }

    fun checkReadable(uri: Uri): CsvFileError? = readFromProvider {
        resolver.openInputStream(uri)?.use { it.read() }
    }.let { firstByte ->
        when (firstByte) {
            null -> CsvFileError.UNREADABLE
            -1 -> CsvFileError.EMPTY
            else -> null
        }
    }

    private inline fun <T> readFromProvider(read: () -> T): T? = try {
        read()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        val CSV_MIME_TYPES = setOf("text/csv", "text/comma-separated-values", "application/csv")
    }
}
