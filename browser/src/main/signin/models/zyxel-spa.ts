/**
 * ZyXEL "Web-Based Configurator" single-page app (seen on a VMG3625-T50B, firmware V550ABTL0b2z; the
 * VMG/EX/DX/PMG families share it). A Vue 2 app renders the form after load and encrypts the
 * credentials itself (RSA + AES), so we only fill its inputs and press its own button.
 *
 * The password box is two inputs with the same id: `.maskPassword` shows asterisks and rebuilds the
 * value from keystrokes (focusing it CLEARS the value), `.unmaskPassword` is hidden and bound
 * straight to the model. We write to the hidden one and never focus anything.
 *
 * The app navigates with history.pushState and no page load, so success is read from the page:
 * its own `isLogin` flag (set only by a successful /UserLogin) plus leaving /login. The side menu is
 * NOT a marker: it is in the DOM on the login page too.
 */
import type { SignInModel } from './types';

/** Strict enough for a non-ZyXEL page never to match: title AND ZyXEL's script AND the app root. */
const FAMILY = `
  var app = document.getElementById('app');
  if (!/Web-Based Configurator/i.test(document.title) || !app ||
      !document.querySelector('script[src$="static/js/zyxel.js"], script[src$="static/js/zyxel.min.js"]')) return 'dom';
`;

/** Defines `form()`: { user, pass, mask, button } or null. */
const FORM = `
  function form() {
    var root = document.getElementById('app');
    if (!root) return null;
    var user = root.querySelector('input#username');
    var mask = root.querySelector('input.maskPassword#userpassword');
    var pass = root.querySelector(mask ? 'input.unmaskPassword#userpassword' : 'input[type="password"]#userpassword');
    var button = root.querySelector('button#loginBtn');
    return user && pass && button ? { user: user, pass: pass, mask: mask, button: button } : null;
  }
`;

export const zyxelSpa: SignInModel = {
  id: 'zyxel-spa',
  verifyTimeoutMs: 20_000, // the app fetches its menu before it leaves /login

  probeScript: (origin) => `(function () {
  if (window.top !== window || window.location.origin !== ${JSON.stringify(origin)}) return 'origin';
  // still parsing (the https copy, after the app moved itself): its scripts are not all there yet
  if (document.readyState === 'loading' && /Web-Based Configurator/i.test(document.title)) return 'wait';
${FAMILY}${FORM}
  var vm = app.__vue__;
  var flags = vm && vm.$store && vm.$store.state && vm.$store.state.guiFlag;
  // the app is about to move itself to https: the form it may show first is about to disappear
  if (flags && flags.HTTP_Redirect_HTTPS && window.location.protocol !== 'https:') return 'wait';
  if (form()) return 'ok';
  if (app.querySelector('#loginBtn, #Login-login input')) return 'dom'; // a login form we do not know
  var route = vm && vm.$route;
  if (route && route.matched && route.matched.length && route.path !== '/login') return 'signed-in';
  return 'wait';
})()`,

  submitFunction: `async function (origin, user, password) {
  if (window.top !== window || window.location.origin !== origin) return 'origin';
${FAMILY}${FORM}
  var f = form();
  if (!f) return 'dom';
  var setValue = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
  function type(el, value) {
    setValue.call(el, value);
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }
  // Vue patches the DOM in a microtask; a frame lets watchers run. (No frame comes in a hidden view.)
  async function tick() {
    await Promise.resolve();
    await new Promise(function (done) {
      window.requestAnimationFrame(function () { done(); });
      window.setTimeout(done, 100);
    });
  }
  type(f.user, user);
  await tick();
  type(f.pass, password);
  await tick();
  for (var i = 0; f.button.disabled && i < 10; i++) await tick();
  function empty() { type(f.user, ''); type(f.pass, ''); }
  if (window.location.origin !== origin || !f.button.isConnected) return 'dom';
  // proof that the app's model took both values: it re-renders the masked box from the model
  if (f.user.value !== user || f.pass.value !== password || (f.mask && f.mask.value !== '*'.repeat(password.length))) {
    empty();
    return 'dom';
  }
  if (f.button.disabled) { empty(); return 'disabled'; }
  f.button.click();
  return 'ok';
}`,

  loginFormShownScript: `!!document.getElementById('loginBtn')`,

  verifyStateScript: (origin) => `(function () {
  if (window.top !== window || window.location.origin !== ${JSON.stringify(origin)}) return 'pending';
  if (!document.getElementById('app')) return 'pending';
  var login = document.getElementById('Login-login');
  if (login || document.getElementById('loginBtn')) {
    // "Invalid Username or Password", "locked", "duplicated login"... all appear as a .memo text
    var memos = document.querySelectorAll('#zypswd, #Login-login .memo');
    for (var i = 0; i < memos.length; i++) {
      var text = memos[i].textContent.trim();
      // one admin session at a time: "This username is already in use." / "duplicated login"
      if (/already in use|already logged|duplicat|another user|other user/i.test(text)) return 'busy';
      if (text) return 'failed';
    }
    return 'login-form';
  }
  var flag = null;
  try { flag = window.localStorage.getItem('isLogin'); } catch (e) {}
  return flag === 'true' && window.location.pathname !== '/login' ? 'logged-in' : 'pending';
})()`,
};
