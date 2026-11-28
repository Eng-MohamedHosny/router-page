package io.github.engmohamedhosny.routerpage.mock

/**
 * Stand-ins for the login pages auto sign-in knows. Only what the generated models look at is
 * copied from the real routers. No page ever logs what was typed.
 */
object SignInPages {

    private const val HEAD = """<meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">"""

    /** Huawei HG531: `#txt_Username`, `#txt_Password`, `SubmitFormWithChallange`, a full-page POST. */
    fun hg531Login(error: String = ""): String = """
        <!doctype html><html><head>$HEAD<title>Login</title></head><body>
        <h3>Mock HG531</h3>
        <p><input type="text" id="txt_Username" placeholder="Username"></p>
        <p><input type="password" id="txt_Password" placeholder="Password"></p>
        <p><button type="button" onclick="SubmitFormWithChallange(1)">Login</button></p>
        <p id="errorCategory">$error</p>
        <form id="loginForm" method="post" action="/index/login.cgi">
          <input type="hidden" name="Username"><input type="hidden" name="Password">
        </form>
        <script>
        function SubmitFormWithChallange(flag) {
          var form = document.getElementById('loginForm');
          form.elements.Username.value = document.getElementById('txt_Username').value;
          form.elements.Password.value = btoa(document.getElementById('txt_Password').value);
          form.submit();
        }
        </script></body></html>
    """.trimIndent()

    const val HG531_HOME = """<!doctype html><html><head><title>HG531 home</title></head><body><h3>Router status</h3></body></html>"""

    /** ZyXEL Web-Based Configurator: a single-page app that renders its form after load. */
    val zyxelIndex: String = """
        <!DOCTYPE html><html><head>$HEAD<title>Welcome to the Web-Based Configurator</title></head>
        <body><div id="app"></div><script src="static/js/zyxel.js"></script></body></html>
    """.trimIndent()

    /** What `__vue__`, `$store.state.guiFlag` and `$route` mean to the probe, without Vue. */
    val zyxelScript: String = """
        (function () {
          var root = document.getElementById('app');
          var store = { state: { guiFlag: { HTTP_Redirect_HTTPS: true } } };
          var route = { path: '/', matched: [] };
          var vm = { ${'$'}store: store };
          Object.defineProperty(vm, '${'$'}route', { get: function () { return route; } });
          root.__vue__ = vm;

          // the real app moves itself to https from script
          if (store.state.guiFlag.HTTP_Redirect_HTTPS && location.protocol !== 'https:') {
            setTimeout(function () { location.replace('https://' + location.host + '/'); }, 300);
            return;
          }

          function show(path) { route = { path: path, matched: [1] }; }

          function login() {
            history.replaceState(null, '', '/login');
            show('/login');
            root.innerHTML = '<div id="Login-login"><h3>Mock ZyXEL</h3>' +
              '<p><input id="username" type="text" placeholder="Username"></p>' +
              '<p><input class="maskPassword" id="userpassword" type="text" readonly placeholder="mask">' +
              '<input class="unmaskPassword" id="userpassword" type="password" placeholder="Password"></p>' +
              '<p><button id="loginBtn" type="button" disabled>Login</button></p>' +
              '<span class="memo" id="zypswd"></span></div>';
            var user = root.querySelector('#username');
            var mask = root.querySelector('.maskPassword');
            var pass = root.querySelector('.unmaskPassword');
            var button = root.querySelector('#loginBtn');
            var model = { user: '', password: '' };
            function changed() {
              model.user = user.value;
              model.password = pass.value;
              // like Vue: the DOM follows the model in a microtask
              Promise.resolve().then(function () {
                mask.value = new Array(model.password.length + 1).join('*');
                button.disabled = !(model.user && model.password.length >= 4);
              });
            }
            user.addEventListener('input', changed);
            pass.addEventListener('input', changed);
            button.addEventListener('click', function () {
              var x = new XMLHttpRequest();
              x.open('POST', '/UserLogin');
              x.setRequestHeader('Content-Type', 'application/json');
              x.onload = function () {
                if (x.status === 200) {
                  localStorage.setItem('isLogin', 'true');
                  history.pushState(null, '', '/home');
                  show('/home');
                  root.innerHTML = '<div id="home"><h3>Connection Status</h3></div>';
                } else {
                  root.querySelector('#zypswd').textContent = 'Invalid Username or Password!';
                }
              };
              x.send(JSON.stringify({ Input_Account: model.user, Input_Passwd: btoa(model.password) }));
            });
          }

          setTimeout(login, 300);
        })();
    """.trimIndent()

    const val BASIC_HOME = """<!doctype html><html><head><title>Basic home</title></head><body><h3>Router status</h3></body></html>"""

    const val DIGEST_HOME = """<!doctype html><html><head><title>Digest home</title></head><body><h3>Router status</h3></body></html>"""

    const val KEEP_ALIVE_INDEX = """<!doctype html><html><head><title>Keep-Alive router</title></head><body><a href="/admin">Admin</a></body></html>"""
}
