/**
 * Most router logins are a user name, a password and a button (some have the password only). This
 * model finds such a form without knowing the router. It is tried LAST, and it refuses whatever could
 * be a settings page: filling one of those can reconfigure the router, and a wrong guess at a login
 * counts towards the router's lockout.
 *
 * Everything runs from the MAIN frame (one Runtime.evaluate / callFunctionOn) and walks the
 * same-origin frames from there; a cross-origin frame is never touched. Nothing is left on `window`.
 * Credentials are never part of any script's source.
 *
 * What to do with the results (fingerprint, verification) is in ../generic.ts.
 */
import type { SignInModel } from './types';

/** Shared by the three scripts. Needs `origin` in scope, and the top window to be that origin. */
const LIBRARY = `
  var SUBMIT = /log ?in|sign ?in|enter|submit|^ok$|دخول|تسجيل الدخول/i;
  var LOGOUT = /log ?out|sign ?out|خروج/i;
  var USER = /user|login|account|admin|usr|uname|uid|اسم المستخدم/i;
  var SETTINGS = /pppoe|ssid|wpa|psk|wi-?fi|wlan|vpn|ddns|snmp|smtp|ftp|samba|radius|new.?pass|confirm|old.?pass|current.?pass|re-?enter|كلمة المرور الجديدة|تأكيد/i;
  var CAPTCHA = /captcha|verify.?code|تحقق/i;
  var APPLY = /apply|save|تطبيق|حفظ/i;
  var ERRORS = /invalid|incorrect|wrong|error|failed|locked|خطأ/i;
  var OPTION_BOX = /remember|keep|save|show|reveal|display|visible|lang|english|arabic|عربي|تذكر|إظهار|اظهار|لغة/i;

  function list(root, selector) { return Array.prototype.slice.call(root.querySelectorAll(selector)); }
  function clean(s) { return String(s == null ? '' : s).replace(/\\s+/g, ' ').trim(); }
  function attr(el, name) { return String(el.getAttribute(name) || '').slice(0, 200); }
  function anyMatch(re, values) { return values.some(function (v) { return re.test(clean(v)); }); }
  function tag(el) { return String(el.tagName).toUpperCase(); }

  function shown(el) {
    if (!el.getClientRects().length) return false;
    var view = el.ownerDocument.defaultView;
    var visibility = view.getComputedStyle(el).visibility;
    if (visibility === 'hidden' || visibility === 'collapse') return false;
    for (var n = el; n && n.nodeType === 1; n = n.parentElement) {
      if (view.getComputedStyle(n).opacity === '0') return false;
    }
    return true;
  }

  /** The top document and every same-origin frame document under it. */
  function frames() {
    var out = [];
    function visit(win, chain, hidden, blank) {
      out.push({ win: win, doc: win.document, chain: chain, hidden: hidden, blank: blank });
      for (var i = 0; i < win.frames.length; i++) {
        try {
          var child = win.frames[i];
          var isBlank = child.location.protocol === 'about:' && child.location.pathname === 'blank';
          if (isBlank ? child.origin !== origin : child.location.origin !== origin) continue;
          var el = child.frameElement;
          var gone = !el || !shown(el) || (window.innerWidth > 10 && (el.offsetWidth <= 1 || el.offsetHeight <= 1));
          visit(child, chain + '.' + i, hidden || gone, isBlank);
        } catch (e) { /* cross-origin: skipped, never touched */ }
      }
    }
    visit(window, '0', false, false);
    return out;
  }

  function fieldAttrs(el) {
    return { name: attr(el, 'name'), id: attr(el, 'id'), placeholder: attr(el, 'placeholder'), autocomplete: attr(el, 'autocomplete') };
  }
  function labelTexts(el) { return Array.prototype.map.call(el.labels || [], function (l) { return l.textContent; }); }
  function isTextBox(el) { return tag(el) === 'INPUT' && (el.type === 'text' || el.type === 'email'); }
  function isButtonInput(el) { return tag(el) === 'INPUT' && /^(submit|button|image|reset)$/.test(el.type); }
  function hasClick(el) { return el.hasAttribute('onclick') || typeof el.onclick === 'function'; }
  // <a href="javascript:Login()">: many old routers' only sign-in button
  function isScriptLink(el) { return tag(el) === 'A' && /^\\s*javascript:/i.test(attr(el, 'href')); }
  function isControl(el) {
    var t = tag(el);
    if (t === 'HTML' || t === 'BODY' || t === 'FRAMESET') return false;
    if (t === 'INPUT') return isButtonInput(el);
    if (t === 'SELECT' || t === 'TEXTAREA' || t === 'FORM') return false;
    return t === 'BUTTON' || t === 'A' || t === 'AREA' || el.getAttribute('role') === 'button' || hasClick(el);
  }
  function controlTexts(el) {
    var out = [el.textContent, attr(el, 'value'), attr(el, 'id'), attr(el, 'title'), attr(el, 'alt'), attr(el, 'aria-label')];
    if (el.querySelectorAll) list(el, 'img[alt]').forEach(function (img) { out.push(attr(img, 'alt')); });
    return out;
  }
  function submitTexts(el) {
    var out = [attr(el, 'value'), attr(el, 'id')];
    if (tag(el) !== 'INPUT') out.push(el.textContent);
    if (tag(el) === 'INPUT' && el.type === 'image') out.push(attr(el, 'alt'));
    list(el, 'img[alt]').forEach(function (img) { out.push(attr(img, 'alt')); });
    return out;
  }
  function submitRank(el) {
    var t = tag(el);
    if ((t === 'INPUT' && el.type === 'submit') || (t === 'BUTTON' && el.type === 'submit' && el.form)) return 0;
    if (t === 'BUTTON' || (t === 'INPUT' && (el.type === 'button' || el.type === 'image'))) return 1;
    return 2;
  }

  /**
   * { verdict: 'ok', form, chain, user, pass, button, formElement } for exactly one plain sign-in form,
   * else { verdict: 'captcha' | 'dom' }.
   */
  function detect() {
    var DOM = { verdict: 'dom' };
    var docs = frames();
    var passwords = [];
    for (var i = 0; i < docs.length; i++) {
      if (docs[i].doc.readyState === 'loading') return DOM;
      list(docs[i].doc, 'input[type="password"]').forEach(function (el) { passwords.push({ el: el, at: docs[i] }); });
    }
    if (passwords.length !== 1) return DOM;
    var pass = passwords[0].el, at = passwords[0].at, doc = at.doc;
    if (at.hidden || !shown(pass) || pass.disabled || pass.value !== '') return DOM;
    if (/new-password/i.test(attr(pass, 'autocomplete'))) return DOM;
    // signed in already: whatever this box is, it is not the way in
    var loggedIn = docs.some(function (d) {
      return !d.hidden && list(d.doc, '*').some(function (el) { return isControl(el) && anyMatch(LOGOUT, controlTexts(el)) && shown(el); });
    });
    if (loggedIn) return DOM;

    var form = pass.form || null;
    var elements = list(doc, '*');
    var textBoxes = elements.filter(function (el) { return isTextBox(el) && shown(el); });
    var before = textBoxes.filter(function (el) { return !el.disabled && (pass.compareDocumentPosition(el) & 2); });
    var submits = elements.filter(function (el) {
      var t = tag(el);
      var kind = t === 'INPUT' ? /^(submit|button|image)$/.test(el.type) : t === 'BUTTON' ? el.type !== 'reset' : isScriptLink(el) || (isControl(el) && hasClick(el));
      return kind && !el.contains(pass) && anyMatch(SUBMIT, submitTexts(el)) && shown(el);
    });

    var box = form;
    if (!box) {
      // the nearest container of the password and a sign-in button, widened to take in a user name box
      for (var a = pass.parentElement; a; a = a.parentElement) {
        if (submits.some(function (s) { return a.contains(s); })) {
          box = box || a;
          if (before.some(function (t) { return a.contains(t); })) { box = a; break; }
        }
        if (a === doc.body) break;
      }
      if (!box) return DOM;
    }
    // old markup (<table><form><tr>) associates controls with a form that does not contain them
    function inBox(el) { return (form && el.form === form) || box.contains(el); }

    var inputs = elements.filter(function (el) {
      return (tag(el) === 'TEXTAREA' || (tag(el) === 'INPUT' && !/^(hidden|submit|button|image|reset|checkbox|radio)$/.test(el.type))) && inBox(el) && shown(el);
    });
    if (inputs.length > 3) return DOM;
    var refused = elements.some(function (el) {
      if (!inBox(el)) return false;
      if (tag(el) === 'SELECT' || (tag(el) === 'INPUT' && el.type === 'radio')) return shown(el);
      if (tag(el) !== 'INPUT' || el.type !== 'checkbox' || !shown(el)) return false;
      var near = [attr(el, 'name'), attr(el, 'id'), attr(el, 'title'), attr(el, 'aria-label')].concat(labelTexts(el));
      var parent = el.parentElement;
      [el.nextSibling, parent, parent && parent.nextElementSibling].forEach(function (n) {
        var words = n ? clean(n.textContent) : '';
        if (words.length < 80) near.push(words);
      });
      return !anyMatch(OPTION_BOX, near);
    });
    if (refused) return DOM;

    var candidates = before.filter(inBox);
    var user = candidates.filter(function (el) {
      return anyMatch(USER, [attr(el, 'name'), attr(el, 'id'), attr(el, 'placeholder'), attr(el, 'aria-label')].concat(labelTexts(el)));
    }).pop() || null;
    if (!user && candidates.length === 1 && textBoxes.filter(inBox).length === 1) user = candidates[0];

    var inScope = submits.filter(inBox);
    inScope.sort(function (x, y) {
      var after = function (el) { return pass.compareDocumentPosition(el) & 4 ? 0 : 1; };
      return submitRank(x) - submitRank(y) || after(x) - after(y);
    });
    var button = inScope[0] || null;
    if (!button) {
      if (!form) return DOM;
      // a form whose button says Apply or Save changes settings: pressing Enter in it would too
      var applies = elements.some(function (el) { return isControl(el) && inBox(el) && anyMatch(APPLY, submitTexts(el)) && shown(el); });
      if (applies) return DOM;
    }

    var words = [];
    elements.forEach(function (el) {
      var t = tag(el);
      if ((t === 'INPUT' && el.type !== 'hidden') || t === 'SELECT' || t === 'TEXTAREA') {
        if (el === button || !shown(el)) return;
        words.push(attr(el, 'name'), attr(el, 'id'), attr(el, 'placeholder'), attr(el, 'aria-label'), attr(el, 'title'));
        if (isButtonInput(el)) words.push(attr(el, 'value'));
        words = words.concat(labelTexts(el));
      } else if (/^(LABEL|LEGEND|CAPTION|H[1-6])$/.test(t) && shown(el)) {
        words.push(el.textContent);
      }
    });
    if (anyMatch(SETTINGS, words)) return DOM;
    if (anyMatch(CAPTCHA, words)) return { verdict: 'captcha' };

    var action = form ? form.getAttribute('action') : '';
    if (action) {
      try { action = new URL(action, doc.baseURI).pathname; } catch (e) { action = String(action); }
    }
    return {
      verdict: 'ok',
      chain: at.chain,
      form: {
        framePath: at.blank ? 'blank:' + (String(at.win.name || '') || at.chain) : String(at.win.location.pathname).slice(0, 400),
        action: String(action || '').slice(0, 400),
        username: user ? fieldAttrs(user) : null,
        password: fieldAttrs(pass),
        visibleInputs: inputs.length,
        submit: button
          ? { id: attr(button, 'id'), text: clean((tag(button) === 'INPUT' ? attr(button, 'value') || attr(button, 'alt') : button.textContent)).slice(0, 100) }
          : null,
      },
      user: user,
      pass: pass,
      button: button,
      formElement: form,
    };
  }

  function canonical(v) {
    if (v === null || typeof v !== 'object') return JSON.stringify(v);
    return '{' + Object.keys(v).sort().map(function (k) { return JSON.stringify(k) + ':' + canonical(v[k]); }).join(',') + '}';
  }
`;

const guard = (origin: string, verdict: string) =>
  `var origin = ${JSON.stringify(origin)};
  if (window.top !== window || window.location.origin !== origin) return ${verdict};`;

export const genericForm: SignInModel = {
  id: 'generic-form',
  generic: true,
  verifyTimeoutMs: 20_000,

  /** a FormProbe (../generic.ts): no element references, no values */
  probeScript: (origin) => `(function () {
  ${guard(origin, "{ verdict: 'origin' }")}
${LIBRARY}
  var r = detect();
  return r.verdict === 'ok' ? { verdict: 'ok', chain: r.chain, form: r.form } : { verdict: r.verdict };
})()`,

  /** `expected` is the canonical form the probe saw (and the user may have been asked about). */
  submitFunction: `async function (origin, user, password, expected) {
  if (window.top !== window || window.location.origin !== origin) return 'origin';
${LIBRARY}
  var r;
  // a throw here would read as "submitted" to the caller: nothing has been sent
  try { r = detect(); } catch (e) { return 'dom'; }
  if (r.verdict !== 'ok' || canonical(r.form) !== expected) return 'dom';
  var pass = r.pass;
  // the box's own window: its events, setter and frames, not the top one's
  var own = pass.ownerDocument.defaultView;
  var setValue = Object.getOwnPropertyDescriptor(own.HTMLInputElement.prototype, 'value').set;
  function type(el, value) {
    setValue.call(el, value);
    el.dispatchEvent(new own.Event('input', { bubbles: true }));
    el.dispatchEvent(new own.Event('change', { bubbles: true }));
    el.dispatchEvent(new own.KeyboardEvent('keyup', { bubbles: true }));
  }
  async function tick() {
    await Promise.resolve();
    await new Promise(function (done) {
      own.requestAnimationFrame(function () { done(); });
      // the top window's timer: a frame that navigates away takes its own timers with it
      window.setTimeout(done, 100);
    });
  }
  // no saved user name (or nowhere to put one): the password only
  var name = r.user && user !== '' && !r.user.readOnly ? r.user : null;
  function empty() { if (name) type(name, ''); type(pass, ''); }
  if (name) { type(name, user); await tick(); }
  type(pass, password);
  await tick();
  for (var i = 0; r.button && r.button.disabled && i < 10; i++) await tick();
  if (window.location.origin !== origin || !pass.isConnected || (r.button && !r.button.isConnected)) return 'dom';
  if ((name && name.value !== user) || pass.value !== password) { empty(); return 'dom'; }
  if (r.button) {
    if (r.button.disabled || r.button.getAttribute('aria-disabled') === 'true') { empty(); return 'disabled'; }
    if (typeof r.button.click === 'function') r.button.click();
    else r.button.dispatchEvent(new own.MouseEvent('click', { bubbles: true, cancelable: true }));
    return 'ok';
  }
  // no button: Enter in the password box, then the form itself
  var form = r.formElement, taken = false;
  function onSubmit() { taken = true; }
  form.addEventListener('submit', onSubmit);
  ['keydown', 'keypress', 'keyup'].forEach(function (kind) {
    var event = new own.KeyboardEvent(kind, { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true });
    if (!pass.dispatchEvent(event)) taken = true;
  });
  form.removeEventListener('submit', onSubmit);
  // a page that handled Enter itself has already sent it: never send twice
  if (!taken && pass.isConnected) {
    var proto = own.HTMLFormElement.prototype;
    if (proto.requestSubmit) proto.requestSubmit.call(form);
    else proto.submit.call(form);
  }
  return 'ok';
}`,

  loginFormShownScript: 'false', // unused: judged by observeScript

  /** a PageLook (../generic.ts) */
  observeScript: (origin) => `(function () {
  ${guard(origin, 'null')}
${LIBRARY}
  var look = { loading: false, docs: {}, elements: 0, errors: [], passwords: [] };
  frames().forEach(function (d) {
    if (d.doc.readyState === 'loading') look.loading = true;
    look.docs[d.chain] = d.win.performance.timeOrigin;
    var all = list(d.doc, '*'), errors = 0;
    if (d.hidden) return;
    all.forEach(function (el) {
      // rendered ones: a page that only shows and hides its panels changes too
      if (el.getClientRects().length) look.elements++;
      if (tag(el) === 'INPUT' && el.type === 'password' && shown(el)) look.passwords.push(fieldAttrs(el));
      if (/^(SCRIPT|STYLE|NOSCRIPT|TITLE)$/.test(tag(el))) return;
      var own = '';
      for (var n = el.firstChild; n; n = n.nextSibling) if (n.nodeType === 3) own += n.nodeValue;
      own = clean(own);
      if (own && ERRORS.test(own) && errors < 100 && shown(el)) {
        errors++;
        look.errors.push({ at: d.chain, text: own.slice(0, 200) });
      }
    });
  });
  return look;
})()`,
};
