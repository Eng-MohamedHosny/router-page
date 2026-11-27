package io.github.engmohamedhosny.routerpage.signin

import java.security.SecureRandom

/**
 * The credential channel's wire format (plan §7 and §16.2): the document-start helper and the two
 * messages that travel over its private port. Pure, so the JVM can test it.
 */
internal object CredentialHelper {

    fun newNonce(random: SecureRandom = SecureRandom()): String = ByteArray(16).also(random::nextBytes).toHex()

    /**
     * The script registered at document start. It runs before any page script, in the main frame
     * only, and holds the constant submit functions: no credential is ever in this source.
     *
     * It accepts the one message that carries the nonce and one port and has no source window (only
     * the app can post such a message), hides it from the page, and from then on talks only over the
     * port: `ready`, then one `{modelId, user, password, origin[, expected]}`, then one verdict.
     *
     * The submit functions are passed in from the global scope, so none of them can see a variable
     * of the helper; there is no `'use strict'`, which they would inherit.
     */
    fun script(submitFunctions: Map<String, String>, nonce: String): String {
        require(nonce.isNotEmpty() && nonce.all { it in "0123456789abcdef" }) { "nonce must be hex" }
        val map = submitFunctions.entries.joinToString(",\n") { (id, source) -> "${Json.scriptLiteral(id)}: $source" }
        return HELPER.replace("__NONCE__", nonce) + "({\n" + map + "\n});\n"
    }

    /** The one message that carries the password; the caller drops it as soon as it is sent. */
    fun payload(modelId: String, user: String, password: CharArray, origin: String, expected: String?): String {
        // sized so it normally never grows, which would leave copies of the password behind
        val out = StringBuilder(128 + 6 * (modelId.length + user.length + password.size + origin.length + (expected?.length ?: 0)))
        out.append("{\"modelId\":")
        Json.appendString(out, modelId)
        out.append(",\"user\":")
        Json.appendString(out, user)
        out.append(",\"password\":")
        Json.appendString(out, java.nio.CharBuffer.wrap(password))
        out.append(",\"origin\":")
        Json.appendString(out, origin)
        if (expected != null) {
            out.append(",\"expected\":")
            Json.appendString(out, expected)
        }
        out.append('}')
        val message = out.toString()
        for (i in out.indices) out.setCharAt(i, ' ')
        return message
    }

    fun isReady(message: String?): Boolean = (Json.parseOrNull(message) as? Map<*, *>)?.get("type") == "ready"

    /** `ok`, `origin`, `dom` or `disabled`; null for anything that is not a verdict. */
    fun verdict(message: String?): String? {
        val map = Json.parseOrNull(message) as? Map<*, *> ?: return null
        if (map["type"] != "verdict") return null
        return map["verdict"] as? String
    }

    // A submit that throws reads as "ok", as on desktop: it may have navigated or already sent, so
    // only verification may decide.
    private val HELPER = """
        (function (submit) {
          if (window !== window.top) return;
          var NONCE = '__NONCE__';
          var stop = Event.prototype.stopImmediatePropagation;
          var add = window.addEventListener, remove = window.removeEventListener;
          var parse = JSON.parse, stringify = JSON.stringify, Wait = Promise;
          var own = Object.prototype.hasOwnProperty;
          function onMessage(e) {
            if (e.source !== null || e.data !== NONCE || !e.ports || e.ports.length !== 1) return;
            stop.call(e);
            remove.call(window, 'message', onMessage, true);
            var port = e.ports[0], used = false;
            function reply(verdict) {
              port.postMessage(stringify({ type: 'verdict', verdict: verdict }));
              port.close();
            }
            port.onmessage = function (event) {
              if (used) return;
              used = true;
              var msg;
              try { msg = parse(event.data); } catch (x) { return reply('dom'); }
              if (window !== window.top || msg.origin !== window.location.origin) return reply('origin');
              if (!own.call(submit, msg.modelId)) return reply('dom');
              var fill = submit[msg.modelId];
              var args = [msg.origin, msg.user, msg.password];
              if (typeof msg.expected === 'string') args.push(msg.expected);
              msg = null;
              new Wait(function (done) { done(fill.apply(null, args)); }).then(
                function (v) { args = null; reply(v === 'ok' || v === 'origin' || v === 'disabled' ? v : 'dom'); },
                function () { args = null; reply('ok'); });
            };
            port.postMessage(stringify({ type: 'ready' }));
          }
          add.call(window, 'message', onMessage, true);
        })
    """.trimIndent()
}
