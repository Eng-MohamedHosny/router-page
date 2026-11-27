package io.github.engmohamedhosny.routerpage.downloads

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import java.io.IOException
import java.io.OutputStream

/** Pure filename + MIME specification for an Android SAF `ACTION_CREATE_DOCUMENT` prompt. */
data class SaveDocumentSpec(
    val filename: String,
    val mimeType: String,
)

/**
 * Pure helpers for saving router downloads through the Storage Access Framework (SAF) on every
 * API level 24–36 with zero storage permissions (plan §5). Activity launcher wiring lives in the UI.
 */
object SafSaveHelper {

    /** Resolves a safe filename and concrete MIME type from `DownloadListener` metadata. */
    fun planSave(
        contentDisposition: String? = null,
        url: String? = null,
        mimeType: String? = null,
        defaultBaseName: String = FilenameResolver.DEFAULT_BASE_NAME,
    ): SaveDocumentSpec {
        val filename = FilenameResolver.resolve(
            contentDisposition = contentDisposition,
            url = url,
            mimeType = mimeType,
            defaultBaseName = defaultBaseName,
        )
        val normalizedMime = FilenameResolver.normalizeMimeType(mimeType, filename)
        return SaveDocumentSpec(filename = filename, mimeType = normalizedMime)
    }

    /** Builds an `ACTION_CREATE_DOCUMENT` intent with a sanitized title and concrete MIME type. */
    fun createDocumentIntent(
        suggestedFilename: String,
        mimeType: String? = null,
    ): Intent {
        val filename = FilenameResolver.sanitize(suggestedFilename) ?: FilenameResolver.DEFAULT_BASE_NAME
        val resolvedMime = FilenameResolver.normalizeMimeType(mimeType, filename)
        return createDocumentIntent(SaveDocumentSpec(filename = filename, mimeType = resolvedMime))
    }

    /** Builds an `ACTION_CREATE_DOCUMENT` intent from a pre-computed [SaveDocumentSpec]. */
    fun createDocumentIntent(spec: SaveDocumentSpec): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = spec.mimeType
            putExtra(Intent.EXTRA_TITLE, spec.filename)
        }

    /**
     * Opens an [OutputStream] for the [Uri] returned by `ACTION_CREATE_DOCUMENT`.
     * Prefers `"wt"` (truncate on overwrite) and falls back to the default write mode for providers
     * that reject `"wt"`.
     */
    @Throws(IOException::class)
    fun openOutputStream(contentResolver: ContentResolver, uri: Uri): OutputStream {
        val stream = try {
            contentResolver.openOutputStream(uri, "wt")
        } catch (_: Exception) {
            null
        } ?: contentResolver.openOutputStream(uri)
        return stream ?: throw IOException("ContentResolver returned null OutputStream for $uri")
    }
}
