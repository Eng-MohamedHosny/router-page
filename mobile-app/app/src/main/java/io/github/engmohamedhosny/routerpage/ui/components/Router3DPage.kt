package io.github.engmohamedhosny.routerpage.ui.components

import android.content.res.AssetManager
import android.net.Uri
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import io.github.engmohamedhosny.routerpage.RpLog
import java.io.ByteArrayInputStream
import java.io.IOException

/**
 * The only things the 3D router's WebView can load: seven files of `assets/r3d`, at
 * `https://appassets.androidplatform.net/r3d/`. Every other request is answered here with a 403, so
 * none of them reaches the network, and none reaches the in-app proxy (whose override is
 * process-wide).
 */
internal class Router3DPage(assets: AssetManager) {

    private val loader = WebViewAssetLoader.Builder()
        .setDomain(HOST)
        .addPathHandler(PATH) { name ->
            val type = FILES[name] ?: return@addPathHandler null
            try {
                WebResourceResponse(type, if (type.startsWith("model/")) null else "utf-8", assets.open("r3d/$name"))
                    .apply { responseHeaders = mapOf("Cache-Control" to "no-store") }
            } catch (_: IOException) {
                null
            }
        }
        .build()

    /** The answer to every request of the page; never null, so WebView never goes to the network. */
    fun respond(method: String, url: Uri): WebResourceResponse {
        val served = if (method == "GET") loader.shouldInterceptRequest(url) else null
        // the loader answers an unknown file with an empty response, which is refused like the rest
        if (served != null && served.data != null) return served
        RpLog.debug { "r3d blocked ${url.scheme}://${url.host}" }
        return forbidden()
    }

    private fun forbidden() = WebResourceResponse(
        "text/plain",
        "utf-8",
        403,
        "Forbidden",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )

    companion object {
        const val HOST = "appassets.androidplatform.net"
        private const val PATH = "/r3d/"

        private val FILES = mapOf(
            "index.html" to "text/html",
            "pace.js" to "text/javascript",
            "router3d.js" to "text/javascript",
            "r3d.js" to "text/javascript",
            "router.glb" to "model/gltf-binary",
            "we.glb" to "model/gltf-binary",
            "antennas.glb" to "model/gltf-binary",
        )

        /** The page showing [model], in [dark] or light; [still] when the phone has animations turned off. */
        fun url(dark: Boolean, still: Boolean, model: Router3DModel = Router3DModel.Rezus): String =
            "https://$HOST${PATH}index.html?model=${model.id}&theme=${if (dark) "dark" else "light"}" +
                if (still) "&motion=reduce" else ""
    }
}
