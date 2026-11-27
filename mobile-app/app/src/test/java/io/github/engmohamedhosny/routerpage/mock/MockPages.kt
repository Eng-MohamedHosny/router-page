package io.github.engmohamedhosny.routerpage.mock

/**
 * The pages the emulator gates load. Each check reports itself with `RPTEST name=value` on the
 * console and in the page, so it shows up in logcat and in a screenshot.
 */
object MockPages {

    /** Listeners the page owns; the app's credential channel message must never reach them. */
    private const val PAGE_LISTENERS = """
        var seen = [];
        window.addEventListener('message', function (e) { seen.push('capture:' + e.data); }, true);
        window.addEventListener('message', function (e) { seen.push('bubble:' + e.data); }, false);
        window.onmessage = function (e) { seen.push('onmessage:' + e.data); };
        window.postMessage('control', '*');
    """

    private fun checks(prefix: String): String = """
        var results = {};
        function report(name, value) {
          results[name] = value;
          console.log('RPTEST $prefix' + name + '=' + value);
          document.getElementById('out').textContent =
            Object.keys(results).sort().map(function (k) { return k + '=' + results[k]; }).join('\n');
        }
        function runXhr() {
          var x = new XMLHttpRequest();
          x.open('GET', '/xhr');
          x.onload = function () { report('xhr', x.responseText === 'xhr-ok' ? 'ok' : 'bad:' + x.status); };
          x.onerror = function () { report('xhr', 'fail'); };
          x.send();
        }
        function runWs() {
          var url = (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws';
          try {
            var ws = new WebSocket(url);
            ws.onopen = function () { ws.send('hi'); };
            ws.onmessage = function (e) { report(ws.url.split(':')[0], e.data === 'echo:hi' ? 'ok' : 'bad'); ws.close(); };
            ws.onerror = function () { report(url.split(':')[0], 'fail'); };
          } catch (e) { report('ws', 'throw'); }
        }
    """

    fun main(secure: Boolean, otherOrigin: String): String = """
        <!doctype html>
        <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
        <title>Mock router login</title>
        <script>$PAGE_LISTENERS</script>
        <link rel="stylesheet" href="/style.css">
        <script src="/sub.js"></script>
        ${if (secure) "<script src=\"$otherOrigin/other.js\"></script>" else ""}
        </head><body>
        <h2>Mock legacy router (${if (secure) "https" else "http"})</h2>
        <form onsubmit="return false">
          <p><input type="text" placeholder="Username"></p>
          <p><input type="password" placeholder="Password"></p>
          <p><button type="button">Log in</button></p>
        </form>
        <div id="css">stylesheet probe</div>
        <pre id="out">running...</pre>
        <script>
        ${checks("")}
        report('script', window.__sub === 'ok' ? 'ok' : 'fail');
        ${if (secure) "report('other-port-script', window.__other === 'ok' ? 'ok' : 'fail');" else ""}
        window.addEventListener('load', function () {
          report('css', getComputedStyle(document.getElementById('css')).color === 'rgb(1, 2, 3)' ? 'ok' : 'fail');
          runXhr();
          runWs();
          setTimeout(function () {
            report('page-messages', JSON.stringify(seen));
            console.log('RPTEST summary ' + JSON.stringify(results));
          }, 4000);
        });
        </script>
        </body></html>
    """.trimIndent()

    fun frameset(secure: Boolean, otherOrigin: String): String = """
        <!doctype html>
        <html><head><meta charset="utf-8"><title>Mock router frames</title></head>
        <frameset rows="60%,40%">
          <frame src="/frame-a">
          <frame src="${if (secure) otherOrigin else ""}/frame-b">
        </frameset></html>
    """.trimIndent()

    fun frame(name: String): String = """
        <!doctype html>
        <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
        <script src="/sub.js"></script></head><body>
        <h3>$name</h3><pre id="out">running...</pre>
        <script>
        ${checks("$name ")}
        report('script', window.__sub === 'ok' ? 'ok' : 'fail');
        runXhr();
        runWs();
        </script></body></html>
    """.trimIndent()

    const val STYLE = "#css { color: rgb(1, 2, 3); }"
    const val SUB_SCRIPT = "window.__sub = 'ok';"
    const val OTHER_SCRIPT = "window.__other = 'ok';"
}
