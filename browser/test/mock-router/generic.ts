/**
 * Routers no model knows, for the generic sign-in: hand-written login pages (each kind in the wild)
 * and settings pages that must never be filled. `fixture` is read on every request, so one mock can
 * play them all. The user is admin, the password the mock's (default 'admin').
 */
import http from 'node:http';

export interface GenericMock {
  fixture: string;
}

type Stats = { logins: number; lastLogin?: { user: string; password: string } };

const page = (body: string, head = '') => `<!doctype html><html><head><meta charset="utf-8"><title>Router</title>${head}</head><body>${body}</body></html>`;

const DASHBOARD = page(
  '<h2 id="home">Status</h2><ul>' + Array.from({ length: 12 }, (_, i) => `<li>Port ${i + 1}: up</li>`).join('') + '</ul>',
);

const BAD = '<div class="msg">Incorrect user name or password</div>';

const form = (action: string, message = '') =>
  `<form method="post" action="${action}"><table>
<tr><td>User Name</td><td><input type="text" name="username" id="username"></td></tr>
<tr><td>Password</td><td><input type="password" name="pwd" id="pwd"></td></tr>
<tr><td></td><td><label><input type="checkbox" name="remember"> Remember me</label></td></tr>
</table><input type="submit" value="Login"></form>${message}`;

const FIELDS = '<input type="text" id="user" placeholder="User"><input type="password" id="pass">';

/** the login is an XHR; the page says what happened, without a navigation */
const xhr = (onAnswer: string, before = '') => `<script>
function go() {
  var x = new XMLHttpRequest();
  x.open('POST', '/glogin-xhr', true);
  x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded');
  x.onload = function () { ${onAnswer} };
  x.send('username=' + encodeURIComponent(document.getElementById('user').value) + '&pwd=' + encodeURIComponent(document.getElementById('pass').value));
  ${before}
}
</script>`;

/** SHA-256 is irrelevant to the browser: any transform of the value before the POST shows the point */
const HASHED = page(`<h1>Router</h1>${FIELDS}<input type="button" id="loginBtn" value="Log In" onclick="doLogin()">
<script>
function scramble(s) { return btoa(unescape(encodeURIComponent(s))).split('').reverse().join(''); }
function doLogin() {
  var f = document.createElement('form');
  f.method = 'post';
  f.action = '/glogin-hashed';
  var fields = { username: document.getElementById('user').value, h: scramble(document.getElementById('pass').value) };
  for (var name in fields) {
    var i = document.createElement('input');
    i.type = 'hidden'; i.name = name; i.value = fields[name];
    f.appendChild(i);
  }
  document.body.appendChild(f);
  f.submit();
}
</script>`);

/** like the HG531: no form, and the only sign-in button is <a href="javascript:..."> */
const JSLINK = HASHED.replace(
  '<input type="button" id="loginBtn" value="Log In" onclick="doLogin()">',
  '<a id="btnLogin" href="javascript:doLogin();">Login</a> <a href="#" onclick="return false" id="btnCancel">Cancel</a>',
);

/** a status page as routers write them: error words everywhere after a perfectly good sign-in */
const ERROR_COUNTERS = page(
  '<h2 id="home">Status</h2><p>0 errors</p><table><tr><td>Failed packets</td><td>0</td></tr><tr><td>Rx errors</td><td>0</td></tr></table><p>Invalid frames: 0</p>' +
    Array.from({ length: 20 }, (_, i) => `<p>Port ${i + 1}: up</p>`).join(''),
);

/** path -> body of the pages one fixture serves at `/` */
const ROOT: Record<string, string> = {
  plain: page(`<h1>Router</h1>${form('/glogin')}`),
  pwonly: page('<h1>Router</h1><form method="post" action="/glogin-pw">Password <input type="password" name="pwd"><button>Login</button></form>'),
  nobutton: page('<h1>Router</h1><form method="post" action="/glogin"><input type="text" name="username"><input type="password" name="pwd"></form>'),
  frameset:
    '<!doctype html><html><head><title>Router</title></head><frameset rows="60,*"><frame src="/banner" name="topFrame"><frame src="/flogin" name="mainFrame"></frameset></html>',
  iframe: page('<h1>Router</h1><iframe src="/flogin" width="420" height="260"></iframe>'),
  blankframe: page(`<h1>Router</h1><iframe id="box" name="loginBox" width="420" height="260"></iframe>
<script>
document.getElementById('box').contentDocument.body.innerHTML = ${JSON.stringify(form('/glogin'))};
</script>`),
  // an opaque origin: not ours to read or touch
  crossframe: page('<h1>Router</h1><iframe sandbox="allow-scripts allow-forms" src="/flogin" width="420" height="260"></iframe>'),
  hashed: HASHED,
  jslink: JSLINK,
  errordash: page(`<h1>Router</h1>${form('/glogin-errordash')}`),
  errorpage: page(`<h1>Router</h1>${form('/glogin-errorpage')}`),
  captcha: page(`<h1>Router</h1><form method="post" action="/glogin">${FIELDS}<input type="text" name="vcode" placeholder="CAPTCHA"><button>Login</button></form>`),
  pppoe: page(
    '<h2>PPPoE Settings</h2><form method="post" action="/apply">Username <input type="text" name="pppUser" value="isp@line">Password <input type="password" name="pppPass" value="secret"><input type="submit" value="Apply"></form>',
  ),
  'pppoe-empty': page(
    '<h2>PPPoE Settings</h2><form method="post" action="/apply">Username <input type="text" name="pppUser">Password <input type="password" name="pppPass"><input type="submit" value="Apply"></form>',
  ),
  wifi: page(
    '<h2>Wireless Settings</h2><form method="post" action="/apply">SSID <input type="text" name="ssid" value="Home">WPA Key <input type="password" name="wpaKey" value="12345678"><input type="submit" value="Apply"></form>',
  ),
  chpass: page(
    '<h2>Account</h2><form method="post" action="/apply">Old <input type="password" name="old">New <input type="password" name="new1">Again <input type="password" name="new2"><input type="submit" value="Apply"></form>',
  ),
  // an account form with nothing in it, and only Apply: Enter in it would change the router
  applyonly: page('<form method="post" action="/apply"><input type="text" name="username"><input type="password" name="pwd"><input type="submit" value="Apply"></form>'),
  logout: page(`<a href="/">Logout</a><h2>Account</h2>${form('/glogin')}`),
  slow: page(
    `<div id="box"><h1>Router</h1>${FIELDS}<button type="button" onclick="go()">Login</button></div>` +
      xhr('', "document.getElementById('box').innerHTML = '<span>Loading...</span>';"),
  ),
  // a hidden error span that is always in the page: only SHOWING it means failure
  hiddenerror: page(
    `<div id="box"><h1>Router</h1>${FIELDS}<button type="button" onclick="go()">Login</button><span id="err" style="display:none">Login failed: wrong password</span></div>` +
      xhr(
        `if (x.status === 200) document.getElementById('box').innerHTML = '<h2 id="home">Status</h2>' + new Array(21).join('<p>Port: up</p>') + '<span style="display:none">error</span>';
    else document.getElementById('err').style.display = '';`,
      ),
  ),
  // the same router after a firmware update: other field names
  renamed: page(
    '<h1>Router</h1><form method="post" action="/glogin"><input type="text" name="username" id="username2"><input type="password" name="pwd" id="pwd2"><input type="submit" value="Login"></form>',
  ),
};

function send(res: http.ServerResponse, body: string, status = 200): void {
  res.writeHead(status, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' });
  res.end(body);
}

async function fields(req: http.IncomingMessage): Promise<URLSearchParams> {
  const chunks: Buffer[] = [];
  for await (const chunk of req) chunks.push(chunk as Buffer);
  return new URLSearchParams(Buffer.concat(chunks).toString('utf8'));
}

export const scrambled = (password: string) => Buffer.from(password, 'utf8').toString('base64').split('').reverse().join('');

export async function handleGeneric(
  mock: GenericMock,
  password: string,
  stats: Stats | undefined,
  req: http.IncomingMessage,
  res: http.ServerResponse,
): Promise<void> {
  const route = new URL(req.url ?? '/', 'http://x').pathname;
  const inFrame = mock.fixture === 'frameset' || mock.fixture === 'iframe' || mock.fixture === 'crossframe';

  const submitted = async (given: (f: URLSearchParams) => { user: string; password: string }, ok: (g: { user: string; password: string }) => boolean) => {
    const g = given(await fields(req));
    if (stats) {
      stats.logins++;
      stats.lastLogin = g;
    }
    return ok(g);
  };
  const right = (g: { user: string; password: string }) => g.user === 'admin' && g.password === password;
  const typed = (f: URLSearchParams) => ({ user: f.get('username') ?? '', password: f.get('pwd') ?? '' });

  if (req.method === 'POST') {
    switch (route) {
      case '/glogin':
        return send(res, (await submitted(typed, right)) ? DASHBOARD : page(`<h1>Router</h1>${form('/glogin', BAD)}`));
      case '/glogin-pw':
        return send(res, (await submitted(typed, (g) => g.user === '' && g.password === password)) ? DASHBOARD : page(`${ROOT.pwonly}${BAD}`));
      case '/flogin-post':
        return send(res, (await submitted(typed, right)) ? DASHBOARD : page(form('/flogin-post', BAD)));
      case '/glogin-hashed': {
        const ok = await submitted(
          (f) => ({ user: f.get('username') ?? '', password: f.get('h') ?? '' }),
          (g) => g.user === 'admin' && g.password === scrambled(password),
        );
        return send(res, ok ? DASHBOARD : page(`${ROOT[mock.fixture]}${BAD}`));
      }
      case '/glogin-xhr': {
        const ok = await submitted(typed, right);
        return send(res, ok ? 'ok' : 'no', ok ? 200 : 401);
      }
      case '/glogin-errordash':
        return send(res, (await submitted(typed, right)) ? ERROR_COUNTERS : page(`<h1>Router</h1>${form('/glogin-errordash', BAD)}`));
      case '/glogin-errorpage':
        return send(res, (await submitted(typed, right)) ? DASHBOARD : page('<p>Invalid password</p><a href="/">go back</a>'));
      case '/apply':
        if (stats) stats.logins++; // anything here is a configuration change that must never happen
        return send(res, 'applied');
    }
  }
  if (route === '/') return send(res, ROOT[mock.fixture] ?? 'no such fixture');
  if (route === '/banner') return send(res, page('<b>Wireless Router</b>'));
  if (route === '/flogin' && inFrame) return send(res, page(form('/flogin-post')));
  if (route === '/ping') return send(res, 'pong');
  return send(res, 'not found', 404);
}
