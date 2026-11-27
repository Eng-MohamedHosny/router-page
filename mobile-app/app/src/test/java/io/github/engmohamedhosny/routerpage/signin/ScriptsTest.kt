package io.github.engmohamedhosny.routerpage.signin

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The registry's substitution and the helper script. The JavaScript checks run in Node when it is
 * on the PATH and are skipped otherwise.
 */
class ScriptsTest {

    private val models = modelRegistry()

    private val hostile = listOf(
        "http://192.168.1.1",
        "http://a\"+alert(1)+\"b",
        "http://a');alert(1);//",
        "http://a\\\";alert(1)//",
        "http://a</script><script>alert(1)</script>",
        "http://a\nalert(1) alert(2) \u0000",
        "http://\${alert(1)}`\$1\\1",
    )

    private val nonce = "0123456789abcdef0123456789abcdef"

    private fun helper(functions: Map<String, String> = models.submitFunctions) = CredentialHelper.script(functions, nonce)

    @Test
    fun theRegistryKeepsItsOrderWithTheGenericModelLast() {
        assertEquals(listOf("huawei-hg531", "zyxel-spa", "generic-form"), models.ids)
        assertEquals(listOf(false, false, true), models.forOrigin(HTTP).map { it.generic })
        assertEquals(listOf(10_000L, 20_000L, 20_000L), models.forOrigin(HTTP).map { it.verifyTimeoutMs })
        assertEquals(models.ids.toSet(), models.submitFunctions.keys)
    }

    @Test
    fun aHostileOriginStaysInsideItsStringLiteral() {
        val clean = models.forOrigin("MARK")
        for (origin in hostile) {
            val literal = Json.scriptLiteral(origin)
            assertEquals(origin, Json.parse(literal))
            assertFalse("</" in literal || "\n" in literal || " " in literal)
            models.forOrigin(origin).zip(clean).forEach { (model, plain) ->
                for ((script, base) in listOf(
                    model.probeScript to plain.probeScript,
                    model.observeScript to plain.observeScript,
                    model.verifyStateScript to plain.verifyStateScript,
                )) {
                    assertEquals(base?.replace("\"MARK\"", literal), script)
                    assertFalse(script.orEmpty().contains("__RP_ORIGIN__"))
                }
            }
        }
    }

    @Test
    fun aMalformedRegistryIsRefused() {
        val bad = listOf(
            "[]",
            "{\"models\":[]}",
            """{"originPlaceholder":"\"X\"","models":[{"id":"a","probeScript":"1","submitFunction":"function(){}","loginFormShownScript":"1"}]}""",
            """{"originPlaceholder":"\"X\"","models":[{"id":"a","probeScript":"\"X\"","submitFunction":"alert(1)","loginFormShownScript":"1"}]}""",
        )
        for (text in bad) {
            try {
                ModelRegistry.load(text.byteInputStream())
                throw AssertionError("accepted $text")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun theHelperHoldsEveryFunctionTheNonceAndTheHandshakeRules() {
        val script = helper()
        assertTrue(script.startsWith("(function (submit) {"))
        assertTrue("window !== window.top" in script)
        assertTrue("var NONCE = '$nonce';" in script)
        assertTrue("e.source !== null || e.data !== NONCE || !e.ports || e.ports.length !== 1" in script)
        assertTrue("Event.prototype.stopImmediatePropagation" in script)
        assertTrue("add.call(window, 'message', onMessage, true)" in script)
        models.submitFunctions.forEach { (id, source) -> assertTrue("\"$id\": $source" in script) }
        assertFalse("'use strict'" in script)
        assertFalse("__RP_ORIGIN__" in script)
        assertFalse("__NONCE__" in script)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aNonceThatIsNotHexNeverReachesTheSource() {
        CredentialHelper.script(emptyMap(), "x';alert(1);'")
    }

    @Test
    fun thePayloadEncodesAnyPassword() {
        for (password in hostile) {
            val message = CredentialHelper.payload("m", "u\"", password.toCharArray(), HTTP, null)
            assertEquals(mapOf("modelId" to "m", "user" to "u\"", "password" to password, "origin" to HTTP), Json.parse(message))
        }
        assertEquals("ok", CredentialHelper.verdict("""{"type":"verdict","verdict":"ok"}"""))
        assertEquals(null, CredentialHelper.verdict("""{"type":"ready"}"""))
        assertFalse(CredentialHelper.isReady("ready"))
        assertFalse(CredentialHelper.isReady(null))
    }

    // ---------------------------------------------------------------- in a JavaScript engine

    private fun node(harness: String, vararg files: Pair<String, String>): String {
        val available = try {
            ProcessBuilder("node", "--version").start().waitFor(20, TimeUnit.SECONDS)
        } catch (_: Exception) {
            false
        }
        assumeTrue("node is not on the PATH", available)
        val dir = tempDir()
        files.forEach { (name, text) -> File(dir, name).writeText(text) }
        File(dir, "harness.js").writeText(harness)
        val out = File(dir, "out.txt")
        val process = ProcessBuilder("node", "harness.js").directory(dir).redirectErrorStream(true).redirectOutput(out).start()
        assertTrue("node hung", process.waitFor(60, TimeUnit.SECONDS))
        assertEquals(out.readText(), 0, process.exitValue())
        return out.readText().trim()
    }

    @Test
    fun theHelperAndEveryScriptParse() {
        val files = ArrayList<Pair<String, String>>()
        files.add("helper.js" to helper())
        var n = 0
        for (model in models.forOrigin(hostile[4])) {
            listOfNotNull(model.probeScript, model.observeScript, model.verifyStateScript, model.loginFormShownScript)
                .forEach { files.add("script${n++}.js" to it) }
        }
        val checked = node(
            """
            const fs = require('fs'), vm = require('vm');
            let n = 0;
            for (const f of fs.readdirSync('.').filter(f => f.endsWith('.js') && f !== 'harness.js')) {
              new vm.Script(fs.readFileSync(f, 'utf8'), { filename: f });
              n++;
            }
            console.log(n);
            """.trimIndent(),
            *files.toTypedArray(),
        )
        assertEquals(files.size.toString(), checked)
    }

    @Test
    fun theHelperFollowsTheHandshakeRules() {
        val functions = mapOf(
            "good" to "function (origin, user, password, expected) { seen.push([origin, user, password, expected]); return 'ok'; }",
            "slow" to "async function (origin, user, password) { await null; return 'disabled'; }",
            "odd" to "function () { return 42; }",
            "throws" to "function () { throw new Error('navigated'); }",
        )
        val result = node(
            """
            const fs = require('fs'), vm = require('vm');
            const ORIGIN = 'http://192.168.1.1', NONCE = '$nonce';
            function world(top) {
              const listeners = [], seen = [];
              const sandbox = { seen, location: { origin: ORIGIN } };
              sandbox.window = sandbox;
              sandbox.top = top ? sandbox : {};
              sandbox.Event = function () {};
              sandbox.Event.prototype.stopImmediatePropagation = function () { this.stopped = true; };
              sandbox.addEventListener = (t, f, capture) => listeners.push({ t, f, capture });
              sandbox.removeEventListener = (t, f) => listeners.splice(listeners.findIndex(l => l.f === f), 1);
              vm.runInNewContext(fs.readFileSync('helper.js', 'utf8'), sandbox);
              return { listeners, seen, sandbox };
            }
            function port() {
              const p = { out: [], closed: false };
              p.postMessage = m => p.out.push(JSON.parse(m));
              p.close = () => { p.closed = true; };
              return p;
            }
            function event(w, data, source, ports) {
              const e = Object.assign(Object.create(w.sandbox.Event.prototype), { data, source, ports });
              if (w.listeners[0]) w.listeners[0].f(e);
              return !!e.stopped;
            }
            async function exchange(message) {
              const w = world(true), p = port();
              event(w, NONCE, null, [p]);
              p.onmessage({ data: typeof message === 'string' ? message : JSON.stringify(message) });
              p.onmessage({ data: JSON.stringify(message) });
              await new Promise(done => setImmediate(done));
              return { out: p.out.map(m => m.verdict || m.type), closed: p.closed, calls: w.seen };
            }
            (async () => {
              const r = {};
              const sub = world(false);
              r.subframe = sub.listeners.length;
              const w = world(true), p = port();
              r.capture = w.listeners.length === 1 && w.listeners[0].capture === true && w.listeners[0].t === 'message';
              r.refused = [
                event(w, 'wrong', null, [p]),
                event(w, NONCE, w.sandbox, [p]),
                event(w, NONCE, null, [p, p]),
                event(w, NONCE, null, []),
              ];
              r.silent = p.out.length === 0;
              r.taken = event(w, NONCE, null, [p]);
              r.ready = p.out;
              r.removed = w.listeners.length;
              const base = { user: 'u', password: 'p', origin: ORIGIN };
              r.good = await exchange({ ...base, modelId: 'good' });
              r.expected = await exchange({ ...base, modelId: 'good', expected: 'form' });
              r.slow = await exchange({ ...base, modelId: 'slow' });
              r.odd = await exchange({ ...base, modelId: 'odd' });
              r.throws = await exchange({ ...base, modelId: 'throws' });
              r.otherOrigin = await exchange({ ...base, modelId: 'good', origin: 'http://10.0.0.1' });
              r.unknown = await exchange({ ...base, modelId: 'toString' });
              r.garbage = await exchange('not json');
              console.log(JSON.stringify(r));
            })();
            """.trimIndent(),
            "helper.js" to helper(functions),
        )
        val r = Json.parse(result) as Map<*, *>
        assertEquals(0L, r["subframe"])
        assertEquals(true, r["capture"])
        assertEquals(listOf(false, false, false, false), r["refused"])
        assertEquals(true, r["silent"])
        assertEquals(true, r["taken"])
        assertEquals(listOf(mapOf("type" to "ready")), r["ready"])
        assertEquals(0L, r["removed"])

        fun verdict(name: String): Any? {
            val exchange = r[name] as Map<*, *>
            assertEquals("$name closed", true, exchange["closed"])
            val out = exchange["out"] as List<*>
            assertEquals("$name answered once", 2, out.size)
            assertEquals("ready", out[0])
            return out[1]
        }
        assertEquals("ok", verdict("good"))
        assertEquals(listOf(listOf("http://192.168.1.1", "u", "p", null)), (r["good"] as Map<*, *>)["calls"])
        assertEquals(listOf(listOf("http://192.168.1.1", "u", "p", "form")), (r["expected"] as Map<*, *>)["calls"])
        assertEquals("disabled", verdict("slow"))
        assertEquals("dom", verdict("odd"))
        assertEquals("ok", verdict("throws"))
        assertEquals("origin", verdict("otherOrigin"))
        assertEquals(emptyList<Any>(), (r["otherOrigin"] as Map<*, *>)["calls"])
        assertEquals("dom", verdict("unknown"))
        assertEquals("dom", verdict("garbage"))
    }

    @Test
    fun theKotlinCanonicalFormIsThePagesOwn() {
        val source = models.submitFunctions.getValue("generic-form")
        val start = source.indexOf("function canonical(v)")
        assertTrue(start > 0)
        val end = source.indexOf("\n  }", start) + 4
        val form = FormDescription(
            framePath = "/a b/ <x>\u007f\u0001\t\"\\",
            action = "تسجيل الدخول 🔑 \uD800",
            username = null,
            password = FieldAttrs("pw", "\b\u000c\r\n", "", "off"),
            visibleInputs = 2,
            submit = SubmitButton("go", "Log in"),
        )
        // the object as the page would hold it, handed over in unsorted order
        val plain = Json.write(Json.parse(form.canonical()))
        val result = node(
            """
            const fs = require('fs');
            eval(fs.readFileSync('canonical.txt', 'utf8'));
            const same = canonical(JSON.parse(fs.readFileSync('form.json', 'utf8'))) === fs.readFileSync('expected.txt', 'utf8');
            console.log(same);
            """.trimIndent(),
            "canonical.txt" to source.substring(start, end),
            "form.json" to plain,
            // a lone surrogate cannot be written to a UTF-8 file, but both sides escape it
            "expected.txt" to form.canonical(),
        )
        assertEquals("true", result)
    }
}
