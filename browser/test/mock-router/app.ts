/**
 * Route handlers for the mock router (plan section 7). One handler serves both the plain-HTTP
 * and the TLS listeners so every fixture is reachable through the forward-proxy path (http://)
 * and the TLS-MITM path (https://).
 *
 * Credentials here are fixtures, not secrets:
 *   form login   admin / admin   (Huawei-like challenge flow; the password is configurable)
 *   Basic/Digest admin / secret
 */
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { createHash, randomBytes } from 'node:crypto';
import { handleGeneric, type GenericMock } from './generic.ts';

export interface AppContext {
  scheme: 'http' | 'https';
  /** Where plain-HTTP `/` redirects to (the TLS front), set once listeners are up. */
  httpsOrigin: () => string;
  /** form-login password (default 'admin') */
  password?: string;
  /** `/` itself demands HTTP auth (admin / secret), like routers that use no login form */
  rootAuth?: 'basic' | 'digest';
  /** what the mock saw: sign-in submissions and Authorization headers */
  stats?: { logins: number; authHeaders: number; lastLogin?: { user: string; password: string } };
  /** a ZyXEL-like single-page app instead of the HG531 pages (test/fixtures/zyxel) */
  zyxel?: { redirectToHttps?: boolean };
  /** hand-written login and settings pages (generic.ts) instead of everything below */
  generic?: GenericMock;
  /** extra pages: path -> HTML, served on both schemes */
  pages?: Record<string, string>;
}

// from browser/, where every runner of the mock starts (Playwright loads this file as CommonJS, vitest and node as ESM)
const ZYXEL = path.resolve('test/fixtures/zyxel');

const sessions = new Set<string>();
const challenges = new Map<string, string>(); // cid -> challenge
const DIGEST_NONCE = randomBytes(8).toString('hex');
const DIGEST_REALM = 'mock-router';

const sha256hex = (s: string) => createHash('sha256').update(s).digest('hex');
const md5 = (s: string) => createHash('md5').update(s).digest('hex');

function parseCookies(header: string | undefined): Record<string, string> {
  const out: Record<string, string> = {};
  for (const part of (header ?? '').split(';')) {
    const i = part.indexOf('=');
    if (i > 0) out[part.slice(0, i).trim()] = part.slice(i + 1).trim();
  }
  return out;
}

function html(res: http.ServerResponse, body: string, status = 200, extra: http.OutgoingHttpHeaders = {}): void {
  res.writeHead(status, { 'Content-Type': 'text/html; charset=utf-8', ...extra });
  res.end(body);
}

function readBody(req: http.IncomingMessage): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = [];
    req.on('data', (c: Buffer) => chunks.push(c));
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

// Compact SHA-256 in plain JS, like routers that ship their own (no WebCrypto dependency).
const SHA256_JS = `
function sha256hex(s){
  function rr(n,x){return (x>>>n)|(x<<(32-n));}
  var K=[],H=[],i,j,c=0,p;
  for(p=2;c<64;p++){var pr=true;for(i=2;i*i<=p;i++){if(p%i===0){pr=false;break;}}
    if(pr){if(c<8)H[c]=(Math.pow(p,.5)%1)*4294967296|0;K[c++]=(Math.pow(p,1/3)%1)*4294967296|0;}}
  var b=[];for(i=0;i<s.length;i++)b.push(s.charCodeAt(i)&255);
  var l=b.length*8;b.push(128);while(b.length%64!==56)b.push(0);
  b.push(0,0,0,0,(l>>>24)&255,(l>>>16)&255,(l>>>8)&255,l&255);
  for(i=0;i<b.length;i+=64){
    var w=[];for(j=0;j<16;j++)w[j]=(b[i+j*4]<<24)|(b[i+j*4+1]<<16)|(b[i+j*4+2]<<8)|b[i+j*4+3];
    for(j=16;j<64;j++){var s0=rr(7,w[j-15])^rr(18,w[j-15])^(w[j-15]>>>3);var s1=rr(17,w[j-2])^rr(19,w[j-2])^(w[j-2]>>>10);w[j]=(w[j-16]+s0+w[j-7]+s1)|0;}
    var a=H[0],bb=H[1],cc=H[2],d=H[3],e=H[4],f=H[5],g=H[6],h=H[7];
    for(j=0;j<64;j++){var S1=rr(6,e)^rr(11,e)^rr(25,e);var ch=(e&f)^(~e&g);var t1=(h+S1+ch+K[j]+w[j])|0;
      var S0=rr(2,a)^rr(13,a)^rr(22,a);var mj=(a&bb)^(a&cc)^(bb&cc);var t2=(S0+mj)|0;
      h=g;g=f;f=e;e=(d+t1)|0;d=cc;cc=bb;bb=a;a=(t1+t2)|0;}
    H[0]=(H[0]+a)|0;H[1]=(H[1]+bb)|0;H[2]=(H[2]+cc)|0;H[3]=(H[3]+d)|0;H[4]=(H[4]+e)|0;H[5]=(H[5]+f)|0;H[6]=(H[6]+g)|0;H[7]=(H[7]+h)|0;}
  var out='';for(i=0;i<8;i++){out+=('00000000'+(H[i]>>>0).toString(16)).slice(-8);}return out;}
`;

const LOGIN_PAGE = `<!doctype html><html><head><meta charset="utf-8"><title>Mock Router Login</title></head><body>
<h1>Mock Router</h1>
<input id="txt_Username" type="text"><input id="txt_Password" type="password">
<button id="btnLogin" type="button">Login</button><div id="msg"></div>
<script>${SHA256_JS}
// JS-set cookie, like the HG531 login page
document.cookie = 'Language=en; path=/';
// IE fallbacks that must stay inert in Chromium (document.all falsy, no ActiveXObject)
window.__ieFallbackUsed = !!(document.all || window.ActiveXObject);
function xhr(method, url, body, cb){
  var x = new XMLHttpRequest();
  x.open(method, url, true);
  if (body) x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded');
  x.onreadystatechange = function(){ if (x.readyState === 4) cb(x); };
  x.send(body || null);
}
// like the HG531: an XHR for the challenge, then a real form POST (a full navigation) to login.cgi
function SubmitFormWithChallange(flag){
  var u = document.getElementById('txt_Username').value, pw = document.getElementById('txt_Password').value;
  xhr('GET', '/html/ajaxref/updatachallangeajax.asp', null, function(r){
    var challenge = r.responseText;
    var form = document.createElement('form');
    form.method = 'post';
    form.action = '/index/login.cgi';
    var fields = { Username: u, Password: sha256hex(btoa(sha256hex(pw)) + challenge), challange: challenge };
    for (var name in fields) {
      var input = document.createElement('input');
      input.type = 'hidden'; input.name = name; input.value = fields[name];
      form.appendChild(input);
    }
    document.body.appendChild(form);
    form.submit();
  });
}
document.getElementById('btnLogin').onclick = function(){ SubmitFormWithChallange(1); };
</script></body></html>`;

const FRAMESET = `<!doctype html><html><head><title>Mock Router Main</title></head>
<frameset rows="60,*"><frame src="/frames/top.html" name="topFrame">
<frameset cols="180,*"><frame src="/frames/menu.html" name="menuFrame"><frame src="/frames/content.html" name="contentFrame"></frameset>
</frameset></html>`;

function parseDigest(header: string): Record<string, string> {
  const out: Record<string, string> = {};
  const re = /(\w+)=(?:"([^"]*)"|([^\s,]*))/g;
  let m: RegExpExecArray | null;
  const body = header.replace(/^Digest\s+/i, '');
  while ((m = re.exec(body))) out[m[1]!] = m[2] ?? m[3] ?? '';
  return out;
}

function httpAuthOk(scheme: 'basic' | 'digest', req: http.IncomingMessage): boolean {
  const auth = req.headers.authorization;
  if (scheme === 'basic') return auth === 'Basic ' + Buffer.from('admin:secret').toString('base64');
  if (!auth || !/^Digest /i.test(auth)) return false;
  const d = parseDigest(auth);
  const ha1 = md5(`admin:${DIGEST_REALM}:secret`);
  const ha2 = md5(`${req.method}:${d.uri}`);
  const expected = md5(`${ha1}:${d.nonce}:${d.nc}:${d.cnonce}:${d.qop}:${ha2}`);
  return d.username === 'admin' && d.nonce === DIGEST_NONCE && d.response === expected;
}

function challengeAuth(scheme: 'basic' | 'digest', res: http.ServerResponse): void {
  const value =
    scheme === 'basic'
      ? `Basic realm="${DIGEST_REALM}"`
      : `Digest realm="${DIGEST_REALM}", qop="auth", nonce="${DIGEST_NONCE}", algorithm=MD5`;
  res.writeHead(401, { 'WWW-Authenticate': value, 'Content-Length': '0' });
  res.end();
}

export async function handleRequest(ctx: AppContext, req: http.IncomingMessage, res: http.ServerResponse): Promise<void> {
  const url = new URL(req.url ?? '/', `${ctx.scheme}://${req.headers.host ?? 'localhost'}`);
  const route = url.pathname;
  const cookies = parseCookies(req.headers.cookie);
  const loggedIn = !!cookies.SessionID && sessions.has(cookies.SessionID);

  if (ctx.generic) return handleGeneric(ctx.generic, ctx.password ?? 'admin', ctx.stats, req, res);
  if (ctx.pages && Object.hasOwn(ctx.pages, route)) return html(res, ctx.pages[route]!);
  if (ctx.zyxel) {
    if (route === '/' || route === '/login') return html(res, fs.readFileSync(path.join(ZYXEL, 'index.html'), 'utf8'));
    if (route.startsWith('/static/js/')) {
      res.writeHead(200, { 'Content-Type': 'text/javascript' });
      return void res.end(route.endsWith('/app.js') ? fs.readFileSync(path.join(ZYXEL, 'app.js')) : '');
    }
    if (route === '/getWebGuiFlag') {
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return void res.end(JSON.stringify({ HTTP_Redirect_HTTPS: !!ctx.zyxel.redirectToHttps, httpsOrigin: ctx.httpsOrigin() }));
    }
    if (route === '/UserLogin' && req.method === 'POST') {
      const body = JSON.parse((await readBody(req)).toString('utf8')) as { Input_Account: string; Input_Passwd: string };
      const given = { user: body.Input_Account, password: Buffer.from(body.Input_Passwd, 'base64').toString('utf8') };
      if (ctx.stats) {
        ctx.stats.logins++;
        ctx.stats.lastLogin = given;
      }
      const ok = given.user === 'admin' && given.password === (ctx.password ?? 'admin');
      res.writeHead(ok ? 200 : 401, { 'Content-Type': 'application/json' });
      return void res.end(JSON.stringify({ result: ok ? 'ZCFG_SUCCESS' : 'Invalid Username or Password' }));
    }
  }

  switch (route) {
    case '/':
      if (ctx.scheme === 'http') {
        // HG531: http:// answers 307 -> https://
        res.writeHead(307, { Location: ctx.httpsOrigin() + '/', 'Content-Length': '0' });
        return void res.end();
      }
      if (ctx.rootAuth) {
        if (req.headers.authorization && ctx.stats) ctx.stats.authHeaders++;
        if (!httpAuthOk(ctx.rootAuth, req)) return challengeAuth(ctx.rootAuth, res);
        return html(res, '<!doctype html><title>Auth Router</title><body id="auth">signed in over http auth</body>');
      }
      return html(res, LOGIN_PAGE);

    case '/plain.html':
      return html(res, '<!doctype html><title>plain</title><body id="plain">plain ok</body>');

    case '/ping':
      res.writeHead(200, { 'Content-Type': 'text/plain' });
      return void res.end('pong');

    case '/redirect307':
      res.writeHead(307, { Location: '/target.html', 'Content-Length': '0' });
      return void res.end();
    case '/target.html':
      return html(res, '<!doctype html><title>target</title><body id="target">redirect target</body>');
    case '/redirect-public':
      res.writeHead(302, { Location: 'https://93.184.216.34/', 'Content-Length': '0' });
      return void res.end();

    // ---- Huawei-like login ------------------------------------------------------------
    case '/html/ajaxref/updatachallangeajax.asp': {
      const cid = randomBytes(8).toString('hex');
      const challenge = randomBytes(12).toString('hex');
      challenges.set(cid, challenge);
      res.writeHead(200, { 'Content-Type': 'text/plain', 'Set-Cookie': `cid=${cid}; Path=/` });
      return void res.end(challenge);
    }
    case '/index/login.cgi': {
      if (req.method !== 'POST') return html(res, 'method', 405);
      const body = new URLSearchParams((await readBody(req)).toString('latin1'));
      const challenge = cookies.cid ? challenges.get(cookies.cid) : undefined;
      if (ctx.stats) ctx.stats.logins++;
      const password = ctx.password ?? 'admin';
      const want = challenge ? sha256hex(Buffer.from(sha256hex(password)).toString('base64') + challenge) : '';
      const jsCookieOk = cookies.Language === 'en'; // the page must have set it from JS
      if (body.get('Username') === 'admin' && body.get('Password') === want && jsCookieOk) {
        const sid = randomBytes(12).toString('hex');
        sessions.add(sid);
        // two Set-Cookie headers on purpose: multi-value headers must survive the proxy
        return html(res, '<!doctype html><title>ok</title><script>location.replace("/main.html")</script>', 200, {
          'Set-Cookie': [`SessionID=${sid}; Path=/; HttpOnly`, 'UserInfo=admin; Path=/'],
        });
      }
      return html(res, LOGIN_PAGE); // wrong password: the login page again, as the real router does
    }
    case '/main.html':
      if (!loggedIn) {
        res.writeHead(302, { Location: '/', 'Content-Length': '0' });
        return void res.end();
      }
      return html(res, FRAMESET);
    case '/frames/top.html':
    case '/frames/menu.html':
      if (!loggedIn) return html(res, 'forbidden', 403);
      return html(res, `<!doctype html><body id="${route.includes('top') ? 'top' : 'menu'}">${route}</body>`);
    case '/frames/content.html':
      if (!loggedIn) return html(res, 'forbidden', 403);
      return html(
        res,
        `<!doctype html><body><div id="ssid">WLAN SSID: MockWiFi</div><div id="lang"></div><div id="shimprobe"></div>
<script>document.getElementById('lang').textContent = /Language=en/.test(document.cookie) ? 'js-cookie-ok' : 'js-cookie-missing';
// what the page's OWN inline script sees of the injected shim (main world, document start)
document.getElementById('shimprobe').textContent = document.documentElement.getAttribute('data-rp-shim') + '/' + window.__rpShimProbe;</script></body>`,
      );
    case '/whoami':
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return void res.end(JSON.stringify({ loggedIn }));

    // ---- HTTP auth ----------------------------------------------------------------------
    case '/auth/basic':
      return httpAuthOk('basic', req) ? html(res, '<body id="auth">basic ok</body>') : challengeAuth('basic', res);
    case '/auth/digest':
      return httpAuthOk('digest', req) ? html(res, '<body id="auth">digest ok</body>') : challengeAuth('digest', res);

    // ---- quirks -------------------------------------------------------------------------
    case '/quirks/malformed': {
      // Raw bytes: HTTP/1.0, control char in a header value, a header line without a colon, a
      // charset=iso-8859-1 body containing raw GB2312 bytes, close-delimited.
      const head =
        'HTTP/1.0 200 OK\r\nContent-Type: text/html; charset=iso-8859-1\r\nX-Weird: a\x01b\r\nGarbageLineNoColon\r\nSet-Cookie: q=1\r\n\r\n';
      const body = Buffer.concat([
        Buffer.from('<html><body id="q">'),
        Buffer.from([0xc4, 0xe3, 0xba, 0xc3]), // "你好" in GB2312, shown as latin1 mojibake
        Buffer.from('</body></html>'),
      ]);
      res.socket!.end(Buffer.concat([Buffer.from(head, 'latin1'), body]));
      return;
    }
    case '/quirks/lenient': {
      // Only what a lenient HTTP parser can swallow: a control char in a value, close-delimited body.
      const head =
        'HTTP/1.0 200 OK\r\nContent-Type: text/html; charset=iso-8859-1\r\nX-Weird: a\x01b\r\nSet-Cookie: q=1\r\n\r\n';
      res.socket!.end(
        Buffer.concat([Buffer.from(head, 'latin1'), Buffer.from('<body>'), Buffer.from([0xc4, 0xe3, 0xba, 0xc3])]),
      );
      return;
    }
    case '/quirks/binary': {
      const all = Buffer.alloc(256);
      for (let i = 0; i < 256; i++) all[i] = i;
      res.writeHead(200, { 'Content-Type': 'application/octet-stream', 'Content-Length': String(all.length) });
      return void res.end(all);
    }
    case '/echo-headers':
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return void res.end(JSON.stringify({ raw: req.rawHeaders, method: req.method, url: req.url }));
    case '/cookies/multi':
      res.writeHead(200, { 'Set-Cookie': ['a=1; Path=/', 'b=2; Path=/'], 'Content-Type': 'text/plain' });
      return void res.end('set');
    case '/cookies/echo':
      res.writeHead(200, { 'Content-Type': 'text/plain' });
      return void res.end(req.headers.cookie ?? '');

    // ---- upload -------------------------------------------------------------------------
    case '/upload': {
      const hash = createHash('sha256');
      let bytes = 0;
      for await (const chunk of req) {
        bytes += (chunk as Buffer).length;
        hash.update(chunk as Buffer);
      }
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return void res.end(JSON.stringify({ bytes, sha256: hash.digest('hex') }));
    }

    default:
      return html(res, 'not found', 404);
  }
}
