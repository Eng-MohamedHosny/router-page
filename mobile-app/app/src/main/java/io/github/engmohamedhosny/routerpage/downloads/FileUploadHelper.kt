package io.github.engmohamedhosny.routerpage.downloads

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import java.util.Locale

/**
 * Normalized SAF picker options derived from `WebChromeClient.FileChooserParams`. Pure JVM model so
 * extension/MIME filtering logic is unit-tested without an Android runtime.
 */
data class FileChooserSpec(
    val primaryMimeType: String,
    val extraMimeTypes: List<String>,
    val allowMultiple: Boolean,
) {
    companion object {
        const val ANY_MIME = "*/*"

        fun fromParams(params: WebChromeClient.FileChooserParams?): FileChooserSpec {
            if (params == null) {
                return FileChooserSpec(ANY_MIME, emptyList(), allowMultiple = false)
            }
            val allowMultiple = params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
            return fromAcceptTypes(params.acceptTypes, allowMultiple)
        }

        /**
         * Maps WebView `acceptTypes` (MIME types, wildcard types, comma-separated lists, or file
         * extensions like `.bin`, `.cfg`, `.xml`) to `ACTION_OPEN_DOCUMENT` MIME filters.
         *
         * Router firmware/backup upload forms commonly declare custom extensions such as `.bin`,
         * `.cfg`, `.conf`, or `.rom`. Because Android SAF only filters by MIME type—and often
         * labels custom files differently across providers—any unrecognized extension or generic
         * `application/octet-stream` widens the filter to [ANY_MIME] so the user is never locked
         * out of selecting their router backup file.
         */
        fun fromAcceptTypes(
            acceptTypes: Array<String>?,
            allowMultiple: Boolean,
        ): FileChooserSpec {
            if (acceptTypes.isNullOrEmpty()) {
                return FileChooserSpec(ANY_MIME, emptyList(), allowMultiple)
            }

            val tokens = acceptTypes
                .flatMap { it.split(',') }
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }

            if (tokens.isEmpty() || ANY_MIME in tokens) {
                return FileChooserSpec(ANY_MIME, emptyList(), allowMultiple)
            }

            val resolved = LinkedHashSet<String>()
            for (token in tokens) {
                when {
                    '/' in token -> {
                        val base = token.substringBefore(';').trim()
                        if (base == ANY_MIME || base == FilenameResolver.DEFAULT_MIME_TYPE) {
                            return FileChooserSpec(ANY_MIME, emptyList(), allowMultiple)
                        }
                        if (isValidMimePattern(base)) {
                            resolved += base
                        } else {
                            return FileChooserSpec(ANY_MIME, emptyList(), allowMultiple)
                        }
                    }
                    token.startsWith(".") -> {
                        val mapped = FilenameResolver.mimeTypeForExtension(token)
                        if (mapped == null || mapped == FilenameResolver.DEFAULT_MIME_TYPE) {
                            // Unmapped/binary router extensions (.bin, .cfg, .rom, ...): do not gray out files.
                            return FileChooserSpec(ANY_MIME, emptyList(), allowMultiple)
                        }
                        resolved += mapped
                    }
                    else -> {
                        return FileChooserSpec(ANY_MIME, emptyList(), allowMultiple)
                    }
                }
            }

            if (resolved.isEmpty()) {
                return FileChooserSpec(ANY_MIME, emptyList(), allowMultiple)
            }
            val list = resolved.toList()
            return if (list.size == 1) {
                FileChooserSpec(primaryMimeType = list.single(), extraMimeTypes = emptyList(), allowMultiple = allowMultiple)
            } else {
                FileChooserSpec(primaryMimeType = ANY_MIME, extraMimeTypes = list, allowMultiple = allowMultiple)
            }
        }

        private fun isValidMimePattern(mime: String): Boolean {
            val slash = mime.indexOf('/')
            if (slash <= 0 || slash == mime.lastIndex) return false
            if (mime.indexOf('/', slash + 1) >= 0) return false
            return !mime.any { it.isWhitespace() }
        }
    }
}

/**
 * Maps `WebChromeClient.onShowFileChooser` parameters to an `ACTION_OPEN_DOCUMENT` SAF intent, and
 * maps the Activity result back to the `Array<Uri>?` expected by `ValueCallback<Array<Uri>>` (plan §5).
 */
object FileUploadHelper {

    fun createOpenDocumentIntent(params: WebChromeClient.FileChooserParams?): Intent =
        createOpenDocumentIntent(FileChooserSpec.fromParams(params))

    fun createOpenDocumentIntent(spec: FileChooserSpec): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = spec.primaryMimeType
            if (spec.extraMimeTypes.isNotEmpty()) {
                putExtra(Intent.EXTRA_MIME_TYPES, spec.extraMimeTypes.toTypedArray())
            }
            if (spec.allowMultiple) {
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }

    /**
     * Converts an `ACTION_OPEN_DOCUMENT` Activity result to the `Array<Uri>?` passed to WebView's
     * `filePathCallback.onReceiveValue(...)`. Returns `null` on cancel or empty selection so the
     * page's `<input type="file">` does not stay wedged.
     */
    fun parseResult(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || data == null) return null
        val clip = data.clipData
        val clipUris = if (clip != null) {
            List(clip.itemCount) { i -> clip.getItemAt(i)?.uri }
        } else {
            emptyList()
        }
        return parseResult(isOk = true, singleUri = data.data, clipUris = clipUris)
    }

    /** Pure overload for JVM unit testing. */
    fun parseResult(
        isOk: Boolean,
        singleUri: Uri?,
        clipUris: List<Uri?>,
    ): Array<Uri>? {
        if (!isOk) return null
        val fromClip = clipUris.filterNotNull()
        if (fromClip.isNotEmpty()) return fromClip.toTypedArray()
        return singleUri?.let { arrayOf(it) }
    }
}
