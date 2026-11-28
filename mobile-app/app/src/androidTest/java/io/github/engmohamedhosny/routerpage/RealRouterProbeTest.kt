package io.github.engmohamedhosny.routerpage

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.ConcurrentHashMap
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * READ-ONLY check of the models' probes on the real routers' login pages. Runs only with
 * `-e realRouters true`. It loads the page as a typed address (no saved router, no credential
 * helper, nothing typed or submitted) and evaluates the credential-free probes.
 *
 * Never add a saved router or a password here.
 */
@RunWith(AndroidJUnit4::class)
class RealRouterProbeTest {

    private val harness = RouterHarness()
    private var launched = false

    @After
    fun stop() {
        if (launched) harness.scenario.close()
    }

    private fun probe(url: String, modelId: String) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realRouters") == "true")
        harness.launch(url)
        launched = true
        val results = ConcurrentHashMap<String, String>()
        try {
            harness.await("$modelId to answer ok on $url", 60_000) {
                Thread.sleep(1_000)
                harness.onActivity { it.debugProbeModels { id, result -> results[id] = result ?: "null" } }
                results[modelId] == "\"ok\""
            }
        } catch (e: AssertionError) {
            throw AssertionError("${e.message}; results=$results", e)
        }
        Log.i("RPPROBE", "$url ${results.entries.joinToString { "${it.key}=${it.value.take(40)}" }}")
        harness.screenshot("real-$modelId")
    }

    @Test
    fun hg531LoginPageIsRecognised() = probe("http://192.168.1.250/", "huawei-hg531")

    // Load over https directly (matching M0 Gate 7): on the emulator, QEMU NAT drops trailing bytes
    // on parallel plain-HTTP Connection:close responses for the ZyXEL's 14 static JS/CSS assets.
    @Test
    fun zyxelLoginPageIsRecognised() = probe("https://192.168.1.1/", "zyxel-spa")
}
