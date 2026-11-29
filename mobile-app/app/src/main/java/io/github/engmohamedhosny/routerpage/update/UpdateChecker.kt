package io.github.engmohamedhosny.routerpage.update

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Asks GitHub whether [repo] has a newer Android release. It only reads: nothing is downloaded or
 * installed. Every failure (no network, rate limit, bad answer) is [UpdateResult.Failed], silently.
 *
 * The request goes over the phone's own default network, not through the router proxy.
 *
 * @param fetch the body of a GET, or null; replaced in tests, which never touch the network
 */
class UpdateChecker(
    private val repo: String,
    private val currentVersionCode: Int,
    private val fetch: (String) -> String? = ::httpsGet,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun check(): UpdateResult {
        if (repo.isBlank()) return UpdateResult.Failed
        return withContext(dispatcher) {
            val body = try {
                fetch("https://api.github.com/repos/$repo/releases?per_page=20")
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                // a SecurityException, or a platform HTTP stack's own surprises
                null
            }
            if (body == null) UpdateResult.Failed else ReleaseParser.read(body, currentVersionCode)
        }
    }
}

private const val TIMEOUT_MS = 8_000
private const val MAX_BYTES = 2 * 1024 * 1024

private fun httpsGet(url: String): String? {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "RouterPage-Android")
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        if (connection.responseCode != HttpsURLConnection.HTTP_OK) return null
        return connection.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (out.size() + read > MAX_BYTES) return null
                out.write(buffer, 0, read)
            }
            out.toString("UTF-8")
        }
    } finally {
        connection.disconnect()
    }
}
