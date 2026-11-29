// The overlay view: ⋮ menu, router menu, add/edit dialog, diagnostics, confirm sign-in, find bar, toast.
// Main sizes this view per request kind; menus/dialogs get the full window, find/toast tight rects.
import type { DiagnosticsInfo, FindResult, OverlayRequest, RouterDraft, SavedRouter, Settings, ThemeId } from '../../../shared/contract';
import { isRtl } from '../../../shared/locale';
import { boot, resolvedLanguage, rp } from '../lib/app';
import { CATALOG, DIALOG_ICONS, ICON_IDS, iconSrc } from '../lib/catalog';
import { h, icon, isIPv4, isolate, morph } from '../lib/dom';
import { anchoredPanelLeft, routerMenuLeft } from '../lib/rtl';
import { catalogTitle, certProblemLabel, t as tr } from '../lib/strings';

const SWATCH: Record<ThemeId, [string, string]> = { sky: ['#0A7CC2', '#0F1115'], midnight: ['#0A7CC2', '#081120'], violet: ['#5B3DF5', '#0B0A18'] };

interface Form { id?: string; name: string; ip: string; icon: string; creds: boolean; user: string; pass: string; hadCreds: boolean; unencrypted: boolean; err: string; errField: string; allIcons: boolean }

/** outer width of the main menu (.menu.main) */
const MAIN_MENU_W = 324;
/** outer width of the diagnostics popover (.diag) */
const DIAG_W = 360;
/** outer width of the router menu: .menu.router (268) + its padding and border */
const ROUTER_MENU_W = 282;
/** height of the router menu with all its items: keeps it inside the window */
const ROUTER_MENU_H = 392;

export async function startOverlay(): Promise<void> {
  const bridge = rp();
  const root = document.getElementById('root')!;
  let req: OverlayRequest | null = null;
  let settings: Settings;
  let routers: SavedRouter[] = [];
  let diag: DiagnosticsInfo | null = null;
  let find: FindResult = { query: '', activeMatch: 0, matches: 0 };
  // what the user typed in the find bar: results arrive later and must not rewrite the input
  let findTyped = '';
  let form: Form | null = null;
  let reqKey = '';
  // the request whose panel is on screen (see show)
  let shownKey = '';

  ({ settings } = await boot((s) => { settings = s; render(); }));
  routers = await bridge.routers.list();
  bridge.routers.onChange((l) => { routers = l; render(); });
  bridge.diagnostics.onChange((d) => { diag = d; if (req?.kind === 'diagnostics') render(); });
  bridge.find.onResult((r) => { find = r; if (req?.kind === 'find') render(); });
  bridge.overlay.onRequest((r) => {
    req = r;
    const key = r ? JSON.stringify(r) : '';
    const fresh = key !== reqKey;
    reqKey = key;
    if (fresh) {
      form = null;
      if (r?.kind === 'find') findTyped = '';
      if (r?.kind === 'routerDialog') {
        const ex = r.routerId ? routers.find((x) => x.id === r.routerId) : undefined;
        const p = r.prefill ?? {};
        form = {
          id: ex?.id, name: p.name ?? ex?.name ?? '', ip: p.ip ?? ex?.ip ?? '', icon: p.icon ?? ex?.icon ?? 'white2c',
          creds: p.rememberSignIn ?? !!ex?.creds, user: p.user ?? ex?.user ?? '', pass: '', hadCreds: !!ex?.creds, unencrypted: !!ex?.unencrypted, err: '', errField: '', allIcons: false,
        };
      }
      if (r?.kind === 'diagnostics') { diag = null; void bridge.diagnostics.get().then((d) => { diag = d; render(); }); }
    }
    render();
    if (fresh) requestAnimationFrame(focusFirst);
  });

  const close = () => bridge.overlay.close();
  const toast = (text: string, tone: 'ok' | 'bad' = 'ok') => bridge.overlay.toast({ tone, text });

  function focusFirst(): void {
    // this runs a frame late (later still on a slow PC): never take the focus from a field the user is
    // already in, or what they type lands in the first one
    if (root.contains(document.activeElement)) return;
    // menus take focus on the panel (arrow keys then move into the items), so nothing looks pre-selected
    const el = root.querySelector<HTMLElement>('[data-autofocus]') ?? root.querySelector<HTMLElement>('.menu, .dialog input, .dialog button, .diag, .findbar input');
    el?.focus();
  }

  // ---- keyboard: Esc closes; arrows move in menus; Tab stays inside dialogs
  document.addEventListener('keydown', (e) => {
    if (!req) return;
    if (e.key === 'Escape') { e.preventDefault(); if (req.kind === 'find') bridge.find.close(); else if (req.kind === 'confirmSignIn') bridge.overlay.respondSignIn(req.requestId, 'deny'); else close(); return; }
    const menu = root.querySelector<HTMLElement>('.menu');
    // the router menu's own shortcuts (HANDOFF section 5): Enter = Open (on a focused item Enter presses that
    // item), F2 = Edit, Del = Remove
    if (menu && req.kind === 'routerMenu' && !e.ctrlKey && !e.altKey) {
      const R = routers.find((x) => x.id === (req as Extract<OverlayRequest, { kind: 'routerMenu' }>).routerId);
      const onItem = document.activeElement instanceof HTMLButtonElement;
      if (R && e.key === 'Enter' && !onItem) { e.preventDefault(); openSaved(R); return; }
      if (R && e.key === 'F2') { e.preventDefault(); editSaved(R); return; }
      if (R && e.key === 'Delete') { e.preventDefault(); removeSaved(R); return; }
    }
    if (menu && ['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(e.key)) {
      e.preventDefault();
      const items = [...menu.querySelectorAll<HTMLElement>('button:not([disabled])')];
      const i = items.indexOf(document.activeElement as HTMLElement);
      const n = e.key === 'Home' ? 0 : e.key === 'End' ? items.length - 1 : e.key === 'ArrowDown' ? (i + 1) % items.length : (i - 1 + items.length) % items.length;
      items[n]?.focus();
    }
    const trap = root.querySelector<HTMLElement>('.dialog, .menu, .diag');
    if (trap && e.key === 'Tab') {
      const f = [...trap.querySelectorAll<HTMLElement>('button:not([disabled]), input')];
      if (!f.length) return;
      const first = f[0], last = f[f.length - 1];
      if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
      else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
    }
  });

  const backdrop = (inner: Node, cls = 'backdrop') => h('div', { class: cls, style: { position: 'absolute', inset: '0' },
    onMousedown: (e: MouseEvent) => { if (e.target === e.currentTarget) close(); },
    onContextmenu: (e: MouseEvent) => { e.preventDefault(); if (e.target === e.currentTarget) close(); } }, inner);

  // ------------------------------------------------------------------ ⋮ main menu
  function mainMenu(r: Extract<OverlayRequest, { kind: 'mainMenu' }>): Node {
    const S = tr();
    const rtl = isRtl(resolvedLanguage(settings));
    const it = (label: string, ic: string, act: () => void, kbd = '', danger = false) =>
      h('button', { class: ['mi', danger && 'danger'], role: 'menuitem', 'data-k': 'mi-' + ic, onClick: act }, icon(ic, 16, 2), h('span', { class: 'l' }, label), h('span', { class: 'k', dir: 'ltr' }, kbd));
    const sep = () => h('div', { class: 'sep', role: 'separator' });
    const set = (p: Partial<Settings>) => void bridge.settings.set(p);
    const zoomRow = h('div', { class: 'zoom-row-m' }, icon('search', 16, 2), h('span', { class: 'l' }, S.mm.zoom),
      h('span', { class: 'zoom-grp' },
        h('button', { 'aria-label': S.mm.zoomOut, 'data-k': 'zoom-out', onClick: () => bridge.browser.zoom(-1) }, '−'),
        h('span', { 'aria-live': 'polite', dir: 'ltr' }, settings.zoomPercent + '%'),
        h('button', { 'aria-label': S.mm.zoomIn, 'data-k': 'zoom-in', onClick: () => bridge.browser.zoom(1) }, '+')),
      h('button', { class: 'fs-btn', 'aria-label': S.mm.fullscreen, 'data-k': 'fullscreen', onClick: () => bridge.browser.fullscreen() }, icon('fullscreen', 16, 2)));
    const themeRow = h('div', { class: 'theme-row' },
      h('span', { class: 'h' }, icon('palette', 16, 2), h('span', null, S.mm.theme)),
      h('span', { class: 'theme-opts', role: 'radiogroup', 'aria-label': S.mm.theme },
        (['sky', 'midnight', 'violet'] as ThemeId[]).map((t) => h('button', { class: 'theme-opt', role: 'radio', 'aria-checked': String(settings.theme === t), 'data-k': 'theme-' + t, title: S.themeNames[t], onClick: () => set({ theme: t }) },
          h('span', { class: 'swatch' }, h('span', { style: { background: SWATCH[t][0] } }), h('span', { style: { background: SWATCH[t][1] } })), S.themeShort[t]))));
    const W = window.innerWidth, H = window.innerHeight;
    const top = r.anchor.y + r.anchor.height + 4;
    const left = anchoredPanelLeft(r.anchor, MAIN_MENU_W, W, rtl);
    // a short window: the menu scrolls instead of running off the bottom
    return backdrop(h('div', { class: 'menu main pop', role: 'menu', tabindex: '-1', 'aria-label': S.menu, 'data-scroll': 'main-menu', style: { top: top + 'px', left: left + 'px', 'max-height': H - top - 8 + 'px' } },
      it(S.mm.newTab, 'plus', () => { bridge.tabs.newTab(); close(); }, 'Ctrl+T'),
      it(S.mm.myRouters, 'router', () => { bridge.nav.showPage('routers'); close(); }, 'Ctrl+Shift+O'),
      it(S.mm.addRouter, 'routerAdd', () => bridge.overlay.open({ kind: 'routerDialog', routerId: null }), 'Ctrl+D'),
      sep(), zoomRow, themeRow,
      it(S.mm.find, 'find', () => bridge.find.open(), 'Ctrl+F'),
      it(S.mm.print, 'print', () => { bridge.browser.print(); close(); }, 'Ctrl+P'),
      sep(),
      it(S.mm.security, 'shield', () => { bridge.nav.showPage('settings', 'current', 'security'); close(); }),
      it(S.mm.signins, 'key', () => { bridge.nav.showPage('settings', 'current', 'signins'); close(); }),
      it(S.mm.clear, 'trash', () => { bridge.browser.clearBrowsingData(); close(); }, 'Ctrl+Shift+Del'),
      sep(),
      it(S.mm.settings, 'gear', () => { bridge.nav.showPage('settings', 'current', 'general'); close(); }),
      it(S.mm.help, 'help', () => { bridge.browser.help(); close(); }, 'F1'),
      it(S.mm.about, 'info', () => { bridge.nav.showPage('settings', 'current', 'about'); close(); }),
      sep(),
      it(S.mm.exit, 'exit', () => bridge.browser.exit())));
  }

  // ------------------------------------------------------------------ router menu
  // The menu closes first: the app shows a toast only once the overlay is free.
  const openSaved = (R: SavedRouter, target: 'current' | 'newTab' | 'newWindow' = 'current') => { bridge.nav.openRouter(R.id, target); close(); };
  const editSaved = (R: SavedRouter) => bridge.overlay.open({ kind: 'routerDialog', routerId: R.id });
  const removeSaved = (R: SavedRouter) => { close(); void bridge.routers.remove(R.id).then(() => toast(tr().tRemoved(isolate(R.name)), 'bad')); };

  function routerMenu(r: Extract<OverlayRequest, { kind: 'routerMenu' }>): Node {
    const S = tr();
    const rtl = isRtl(resolvedLanguage(settings));
    const R = routers.find((x) => x.id === r.routerId);
    if (!R) { queueMicrotask(close); return h('div'); }
    const it = (label: string, ic: string, act: () => void, kbd = '', danger = false) =>
      h('button', { class: ['mi', danger && 'danger'], role: 'menuitem', onClick: act }, icon(ic, 16, 2), h('span', { class: 'l' }, label), h('span', { class: 'k', dir: 'ltr' }, kbd));
    const sep = () => h('div', { class: 'sep', role: 'separator' });
    const a = r.anchor;
    const W = window.innerWidth, H = window.innerHeight;
    const x = routerMenuLeft(a, ROUTER_MENU_W, W, rtl);
    let y = a.width > 0 ? a.y + a.height + 4 : a.y;
    y = Math.max(8, Math.min(y, H - ROUTER_MENU_H - 8));
    return backdrop(h('div', { class: 'menu router pop', role: 'menu', tabindex: '-1', 'aria-label': `${R.name} · ${R.ip}`, 'data-scroll': 'router-menu', style: { left: x + 'px', top: y + 'px', 'max-height': H - y - 8 + 'px' } },
      h('div', { class: 'menu-head' }, h('bdi', null, R.name), ' · ', h('span', { dir: 'ltr' }, R.ip)),
      it(S.rm.open, 'arrow', () => openSaved(R), 'Enter'),
      it(S.rm.newTab, 'tab', () => openSaved(R, 'newTab'), 'Ctrl+click'),
      it(S.rm.newWindow, 'window', () => openSaved(R, 'newWindow'), 'Shift+click'),
      sep(),
      it(S.rm.copy, 'copy', () => { close(); void bridge.routers.copyIp(R.id).then(() => toast(S.tCopied(R.ip))); }),
      it(S.rm.check, 'pulse', () => { close(); void bridge.routers.check([R.id]).then(([s]) => s?.status === 'online' ? toast(S.tAnswered(isolate(R.name), s.ms ?? 3)) : toast(S.tNotAnswering(isolate(R.name)), 'bad')); }),
      R.creds
        ? it(S.rm.forgetSignIn, 'key', () => { close(); void bridge.routers.forgetSignIn(R.id).then(() => toast(S.tForgot(isolate(R.name)))); })
        : it(S.rm.saveSignIn, 'key', () => bridge.overlay.open({ kind: 'routerDialog', routerId: R.id, prefill: { rememberSignIn: true } })),
      it(S.rm.edit, 'edit', () => editSaved(R), 'F2'),
      sep(),
      it(S.rm.remove, 'trash', () => removeSaved(R), 'Del', true)));
  }

  // ------------------------------------------------------------------ add / edit dialog
  function dialog(): Node {
    const S = tr();
    const f = form!;
    const isEdit = !!f.id;
    const inp = (k: 'name' | 'ip' | 'user' | 'pass', attrs: Record<string, unknown>) => h('input', {
      class: ['field', (k === 'user' || k === 'pass') && 'sm', f.errField === k || (k === 'pass' && f.errField === 'password') ? 'err' : null], value: f[k], 'data-k': 'dlg-' + k, autocomplete: 'off', spellcheck: 'false',
      onInput: (e: Event) => { f[k] = (e.target as HTMLInputElement).value; if (f.err) { f.err = ''; f.errField = ''; render(); } },
      onKeydown: (e: KeyboardEvent) => { if (e.key === 'Enter') void save(); },
      ...attrs,
    });
    const save = async () => {
      const SNow = tr();
      const name = f.name.trim(), ip = f.ip.trim();
      if (!name || !ip) { f.err = SNow.errNameIp; f.errField = !name ? 'name' : 'ip'; render(); return; }
      if (!isIPv4(ip)) { f.err = SNow.errIp; f.errField = 'ip'; render(); return; }
      const d: RouterDraft = { id: f.id, name, ip, icon: f.icon, rememberSignIn: f.creds };
      if (f.creds) { d.user = f.user.trim(); if (f.pass) d.password = f.pass; }
      else if (f.hadCreds) d.password = '';
      const res = await bridge.routers.save(d);
      if (!res.ok) { f.err = res.message; f.errField = res.field; render(); return; }
      f.pass = '';
      close();
      toast(isEdit ? SNow.tSaved(isolate(res.router.name)) : SNow.tAdded(isolate(res.router.name)));
    };
    // the quick row keeps the chosen icon on show even when it was picked from the whole set
    const quick = DIALOG_ICONS.includes(f.icon) || !ICON_IDS.includes(f.icon) ? DIALOG_ICONS : [...DIALOG_ICONS.slice(0, -1), f.icon];
    const pick = (id: string) => {
      const cat = CATALOG.find((c) => c.id === id);
      return h('button', { class: 'dlg-icon', role: 'radio', 'aria-checked': String(f.icon === id), 'aria-label': S.iconLabel(id), title: cat ? catalogTitle(cat.id, cat.title) : undefined, 'data-k': 'icon-' + id, onClick: () => { f.icon = id; render(); } }, h('img', { src: iconSrc(id), alt: '' }));
    };
    const toggleIcons = () => {
      f.allIcons = !f.allIcons;
      render();
      root.querySelector('.icon-grid [aria-checked="true"]')?.scrollIntoView({ block: 'nearest' });
    };
    // the address is another saved router's: say so under the fields, and offer to edit that one
    const twin = f.errField === 'ip' && f.err ? routers.find((x) => x.ip === f.ip.trim() && x.id !== f.id) : undefined;
    const editTwin = () => bridge.overlay.open({
      kind: 'routerDialog', routerId: twin!.id,
      ...(f.creds ? { prefill: { rememberSignIn: true, ...(f.user.trim() ? { user: f.user.trim() } : {}) } } : {}),
    });
    const more = h('button', { class: 'dlg-icon more', 'aria-label': f.allIcons ? S.fewerIcons : S.moreIcons, title: f.allIcons ? S.fewerIcons : S.moreIcons, 'aria-expanded': String(f.allIcons), 'data-k': 'icon-more', onClick: toggleIcons },
      icon(f.allIcons ? 'chevronUp' : 'chevronDown', 16, 2.4), h('span', null, f.allIcons ? S.less : S.more));
    return h('div', { class: 'scrim', onMousedown: (e: MouseEvent) => { if (e.target === e.currentTarget) close(); } },
      h('div', { class: 'dialog pop', role: 'dialog', 'aria-modal': 'true', 'aria-label': isEdit ? S.dlgEdit : S.dlgAdd, 'data-scroll': 'dialog' },
        h('div', { class: 'dlg-head' }, h('h2', null, isEdit ? S.dlgEdit : S.dlgAdd), h('button', { class: 'x-btn', 'aria-label': S.close, onClick: close }, icon('close', 16, 2.2))),
        h('div', { class: 'dlg-row' },
          h('label', { style: { flex: '1.3' } }, h('span', { class: 'lbl' }, S.name), inp('name', { dir: 'auto', placeholder: S.namePh, 'data-autofocus': '' })),
          h('label', { style: { flex: '1' } }, h('span', { class: 'lbl' }, S.ipAddress), inp('ip', { dir: 'ltr', placeholder: S.ipPh }))),
        twin ? h('div', { class: 'dup-note', role: 'alert' }, h('span', null, f.err),
          h('button', { class: 'link', 'data-k': 'dlg-edit-twin', onClick: editTwin }, S.editInstead)) : null,
        h('div', { class: 'dlg-icons' }, h('span', { class: 'lbl' }, S.icon),
          f.allIcons
            ? h('div', { class: 'icon-grid', role: 'radiogroup', 'aria-label': S.icon, 'data-scroll': 'dlg-icons' }, ICON_IDS.map(pick), more)
            : h('div', { class: 'row', role: 'radiogroup', 'aria-label': S.icon }, quick.map(pick), more)),
        h('div', { class: 'creds', style: { 'margin-top': '0' } },
          h('div', { class: 'creds-head' },
            h('button', { class: 'switch', role: 'switch', 'aria-checked': String(f.creds), 'data-k': 'dlg-creds', 'aria-label': S.rememberSignIn, onClick: () => { f.creds = !f.creds; render(); } }, h('span')),
            h('span', { class: 't' }, h('b', null, S.rememberSignIn), h('span', null, S.rememberSignInNote), f.creds && f.unencrypted ? h('span', { class: 'http-note', 'data-testid': 'http-note' }, S.httpNote) : null)),
          f.creds ? h('div', { class: 'creds-fields' },
            inp('user', { 'aria-label': S.username, placeholder: S.usernamePh }),
            inp('pass', { type: 'password', 'aria-label': S.password, placeholder: f.hadCreds ? S.passwordSavedPh : S.password })) : null),
        h('div', { class: 'dlg-actions' },
          isEdit ? h('button', { class: 'btn-danger', onClick: () => { const n = f.name; void bridge.routers.remove(f.id!).then(() => { close(); toast(tr().tRemoved(isolate(n)), 'bad'); }); } }, S.remove) : null,
          h('span', { class: 'err', role: 'alert' }, twin ? '' : f.err),
          h('button', { class: 'btn-ghost', onClick: close }, S.cancel),
          h('button', { class: 'btn-primary', onClick: () => void save() }, isEdit ? S.saveChanges : S.addRouter))));
  }

  // ------------------------------------------------------------------ diagnostics popover
  function diagnostics(r: Extract<OverlayRequest, { kind: 'diagnostics' }>): Node {
    const S = tr();
    const rtl = isRtl(resolvedLanguage(settings));
    const W = window.innerWidth;
    const d = diag;
    const kv = (k: string, v: string | null | undefined, warn = false, ltr = false) =>
      v ? h('div', { class: 'kv' }, h('span', null, k), h('b', { class: warn ? 'warn' : null, dir: ltr ? 'ltr' : null }, v)) : null;
    const c = d?.connection;
    const left = anchoredPanelLeft(r.anchor, DIAG_W, W, rtl);
    return backdrop(h('div', { class: 'diag pop', role: 'dialog', tabindex: '-1', 'aria-label': S.diagnostics, style: { top: r.anchor.y + r.anchor.height + 4 + 'px', left: left + 'px' } },
      h('div', { class: 'diag-title' }, icon('pulse', 18, 2), S.diagTitle),
      !d ? h('div', { class: 'diag-note' }, icon('spinner', 14, 2.6, { class: 'spin' }))
        : c ? h('div', { class: 'diag-sec' },
          kv(S.diagRows.address, d.address, false, true), kv(S.diagRows.mode, S.diagModes[c.mode]), kv(S.diagRows.tls, c.tlsVersion, true, true), kv(S.diagRows.cipher, c.cipher, false, true),
          kv(S.diagRows.cert, c.certSubject, false, true), kv(S.diagRows.valid, c.certValidTo, false, true), kv(S.diagRows.handshake, c.handshakeMs != null ? c.handshakeMs + ' ms' : null, false, true),
          c.certProblems.length ? kv(S.diagRows.problems, c.certProblems.map((p) => certProblemLabel(p)).join(' · '), true) : null)
        : h('div', { class: 'diag-note' }, S.diagInternal),
      d ? h('div', { class: 'diag-sec' }, h('h4', null, S.diagNetwork),
        kv(S.diagWifi, d.network.wifiName ?? S.ethernet), kv(S.diagPc, d.network.pcIp, false, true), kv(S.diagGateway, d.network.gateway, false, true),
        kv(S.diagApp, S.diagAppLine(d.app.version, d.app.channel === 'modern' ? 'Modern' : 'Legacy', S.installKinds[d.app.installKind], d.app.lowResource, d.app.hardwareAcceleration))) : null,
      h('div', { class: 'diag-actions' }, h('button', { class: 'btn-secondary', onClick: () => { void bridge.diagnostics.copyReport().then(() => { close(); toast(tr().tReportCopied); }); } }, icon('copy', 15, 2), S.copyReport))));
  }

  // ------------------------------------------------------------------ confirm sign-in (not on the canvas; same style as the dialog)
  function confirm(r: Extract<OverlayRequest, { kind: 'confirmSignIn' }>): Node {
    const S = tr();
    const ans = (a: 'allow' | 'allow-and-update' | 'deny') => bridge.overlay.respondSignIn(r.requestId, a);
    const cert = r.reason === 'cert-changed';
    const generic = r.reason === 'generic-first-use' || r.reason === 'generic-form-changed';
    const title = cert ? S.csCertTitle(isolate(r.name)) : r.reason === 'generic-form-changed' ? S.csFormChangedTitle(isolate(r.name)) : S.csAskTitle(isolate(r.name));
    const text = cert ? S.csCertText(r.ip) : generic ? S.csFoundText(r.ip, r.path ?? '/', r.user) : S.csAskText(r.user, r.ip);
    return h('div', { class: 'scrim' },
      h('div', { class: 'dialog narrow pop', role: 'alertdialog', 'aria-modal': 'true', 'aria-label': title },
        h('div', { class: 'dlg-title-row' }, h('span', { class: ['dlg-ic', cert && 'warn'] }, icon(cert ? 'shield' : 'key', 22, 2)), h('h2', null, title)),
        h('p', { class: 'dlg-text' }, text),
        r.unencrypted ? h('p', { class: 'dlg-text http-note', 'data-testid': 'http-note' }, S.httpNote) : null,
        h('div', { class: 'dlg-actions' },
          h('span', { class: 'grow' }),
          h('button', { class: 'btn-ghost', onClick: () => ans('deny') }, cert ? S.csCertDeny : S.csAskDeny),
          cert ? h('button', { class: 'btn-secondary', onClick: () => ans('allow') }, S.csCertAllow) : null,
          h('button', { class: 'btn-primary', 'data-autofocus': '', onClick: () => ans(cert ? 'allow-and-update' : 'allow') }, cert ? S.csCertUpdate : S.csAskAllow))));
  }

  // ------------------------------------------------------------------ find bar + toast (tight bounds)
  function findBar(): Node {
    const S = tr();
    return h('div', { class: 'findbar', role: 'search' },
      icon('search', 16, 2),
      h('input', { type: 'text', 'aria-label': S.findPh, placeholder: S.findPh, value: findTyped, 'data-k': 'find', 'data-autofocus': '',
        onInput: (e: Event) => { findTyped = (e.target as HTMLInputElement).value; bridge.find.query(findTyped); },
        onKeydown: (e: KeyboardEvent) => { if (e.key === 'Enter') { if (e.shiftKey) bridge.find.prev(); else bridge.find.next(); } } }),
      h('span', { class: 'count', 'aria-live': 'polite', 'data-testid': 'find-count' }, S.findCount(find.activeMatch, find.matches)),
      h('button', { class: 'tb-btn', 'aria-label': S.findPrev, onClick: () => bridge.find.prev() }, icon('chevronUp', 16, 2)),
      h('button', { class: 'tb-btn', 'aria-label': S.findNext, onClick: () => bridge.find.next() }, icon('chevronDown', 16, 2)),
      h('button', { class: 'tb-btn', 'aria-label': S.findClose, onClick: () => bridge.find.close() }, icon('close', 14, 2.2)));
  }

  function render(): void {
    const r = req;
    let n: Node | null = null;
    if (!r) n = null;
    else if (r.kind === 'mainMenu') n = mainMenu(r);
    else if (r.kind === 'routerMenu') n = routerMenu(r);
    else if (r.kind === 'routerDialog') n = form ? dialog() : null;
    else if (r.kind === 'diagnostics') n = diagnostics(r);
    else if (r.kind === 'confirmSignIn') n = confirm(r);
    else if (r.kind === 'find') n = findBar();
    else if (r.kind === 'toast') n = h('div', { class: ['toast', r.toast.tone === 'bad' && 'bad'], role: 'status' }, h('span', { class: 'dot' }), h('span', { class: 't' }, r.toast.text));
    show(n);
  }

  /**
   * A dialog or menu already on screen for this request keeps its backdrop and panel: only what is inside
   * the panel is replaced, so the entry animation plays once and nothing flashes. (Their own listeners
   * only ever close the overlay.)
   */
  // (a function, not a const: the first render happens before this line is reached)
  function panelOf(el: Node | null): HTMLElement | null {
    return el instanceof Element ? el.querySelector<HTMLElement>(':scope > .dialog, :scope > .menu, :scope > .diag') : null;
  }
  function show(n: Node | null): void {
    const old = shownKey === reqKey ? panelOf(root.firstElementChild) : null;
    const next = panelOf(n);
    shownKey = reqKey;
    if (!old || !next) return morph(root, n);
    const top = old.scrollTop;
    for (const name of ['class', 'aria-label']) {
      const value = next.getAttribute(name);
      if (value !== null && value !== old.getAttribute(name)) old.setAttribute(name, value);
    }
    old.style.cssText = next.style.cssText;
    morph(old, [...next.childNodes]);
    old.scrollTop = top;
  }
  // main sizes this view per request kind, possibly after the request arrives: lay out again on resize
  window.addEventListener('resize', () => render());
  render();
}
