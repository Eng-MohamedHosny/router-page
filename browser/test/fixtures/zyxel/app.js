/*
 * A hand-written stand-in for the ZyXEL "Web-Based Configurator" Vue app (no vendor code). It keeps
 * the behaviour the sign-in model depends on:
 *   - the form is rendered after load (settings are fetched first), at history path /login;
 *   - inputs are bound like v-model: the DOM is re-rendered FROM the model in a microtask;
 *   - the password is two inputs with one id; focusing either CLEARS the model, and the masked one
 *     does not take a plain value;
 *   - the button is disabled until the model holds a long enough user name and password;
 *   - signing in is an AJAX call: no page load; success sets localStorage.isLogin and pushes "/";
 *     failure shows #zypswd;
 *   - HTTP_Redirect_HTTPS moves an http page to https after the settings arrive.
 */
(function () {
  var root = document.getElementById('app');
  var state = { guiFlag: {} };
  var vm = { $store: { state: state }, $route: { path: '/', matched: [] } };
  root.__vue__ = vm;
  root.innerHTML = '<div class="wrapper"><div class="header"><div class="navbtn hide"></div></div><div id="navbar_logout">Logout</div></div>';
  var wrapper = root.firstChild;

  function go(path) {
    window.history.pushState({}, '', path);
    vm.$route = { path: path, matched: [{}] };
  }

  function login() {
    var model = { username: '', password: '' };
    var view = document.createElement('div');
    view.id = 'Login-login';
    view.innerHTML =
      '<form class="loginbox"><div class="form-group"><input type="text" id="username" autocomplete="off"><div class="memo"></div></div>' +
      '<div class="form-group"><input type="text" id="userpassword" class="maskPassword" autocomplete="off">' +
      '<input type="text" id="userpassword" class="unmaskPassword" autocomplete="off" style="display:none"><div class="memo"></div></div>' +
      '<button id="loginBtn" type="button" disabled><span>Login</span></button></form>';
    wrapper.appendChild(view);
    var user = view.querySelector('#username');
    var mask = view.querySelector('.maskPassword');
    var plain = view.querySelector('.unmaskPassword');
    var button = view.querySelector('#loginBtn');
    var scheduled = false;
    function render() {
      if (scheduled) return;
      scheduled = true;
      Promise.resolve().then(function () {
        scheduled = false;
        user.value = model.username;
        mask.value = new Array(model.password.length + 1).join('*');
        plain.value = model.password;
        button.disabled = !(model.username.length > 1 && model.password.length > 3);
      });
    }
    user.addEventListener('input', function () { model.username = user.value; render(); });
    plain.addEventListener('input', function () { model.password = plain.value; render(); });
    // the real masked box rebuilds the value from keystrokes: a value set by script garbles it
    mask.addEventListener('input', function () { model.password = 'garbled'; render(); });
    [mask, plain].forEach(function (el) {
      el.addEventListener('focus', function () { model.password = ''; render(); });
    });
    button.addEventListener('click', function () {
      var memo = view.querySelectorAll('.memo')[1];
      memo.textContent = '';
      var x = new XMLHttpRequest();
      x.open('POST', '/UserLogin', true);
      x.setRequestHeader('Content-Type', 'application/json');
      x.onload = function () {
        if (x.status !== 200) {
          memo.id = 'zypswd';
          memo.textContent = 'Invalid Username or Password';
          return;
        }
        window.localStorage.setItem('isLogin', 'true');
        // the route guard fetches the menu before the view changes
        window.setTimeout(function () {
          go('/');
          wrapper.removeChild(view);
          wrapper.querySelector('.navbtn').classList.remove('hide');
          var cards = document.createElement('div');
          cards.id = 'cardpage-view';
          cards.innerHTML = 'Connection Status <input type="password" value="wifi-key">';
          wrapper.appendChild(cards);
        }, 300);
      };
      x.send(JSON.stringify({ Input_Account: model.username, Input_Passwd: window.btoa(unescape(encodeURIComponent(model.password))) }));
    });
  }

  var x = new XMLHttpRequest();
  x.open('GET', '/getWebGuiFlag', true);
  x.onload = function () {
    var flags = JSON.parse(x.responseText);
    state.guiFlag = flags;
    var redirect = flags.HTTP_Redirect_HTTPS && window.location.protocol !== 'https:';
    // like the real route guard: it asks to move to https and STILL shows the form meanwhile
    window.setTimeout(function () {
      window.localStorage.setItem('isLogin', 'false');
      go('/login');
      login();
      if (redirect) window.setTimeout(function () { window.location.href = flags.httpsOrigin + '/login'; }, 400);
    }, 500);
  };
  x.send();
})();
