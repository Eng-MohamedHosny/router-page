// Loading (idea 1, 00d loading view), Error (00d error view), Settings (00d settings view) and
// Onboarding (00b).
import type { LanguageSetting, RouterDraft, SettingsSection, ThemeId } from '../../../shared/contract';
import { rp } from '../lib/app';
import { CATALOG, iconSrc } from '../lib/catalog';
import { h, icon, isIPv4, isolate } from '../lib/dom';
import { catalogTitle, t as tr } from '../lib/strings';
import { type Ctx, footer, runScan, savedFor } from './ctx';

// ------------------------------------------------------------------ loading
export function loadingScreen(c: Ctx): Node[] {
  const S = tr();
  const p = c.st.progress;
  if (!p) return [h('div', { class: 'loading' })];
  const done = p.stages.filter((s) => s.state === 'done').length;
  queueMicrotask(() => c.setLit('load', done * 2));
  return [h('div', { class: 'loading', 'data-scroll': 'loading', 'aria-live': 'polite' },
    c.art('load', p.router.icon ?? 'white2c', 'steps', 'loading-art'),
    h('h1', null, S.openingRouter(isolate(p.router.name))),
    h('p', { class: 'ip', dir: 'ltr' }, p.router.ip),
    h('div', { class: 'stages glass' }, p.stages.map((s) =>
      h('div', { class: ['stage', s.state, s.state !== 'pending' && 'reached'] },
        h('span', { class: 'c' },
          s.state === 'done' ? icon('check', 13, 3) : s.state === 'running' ? icon('spinner', 14, 3, { class: 'spin' }) : s.state === 'failed' ? icon('close', 12, 3) : null),
        s.label))))];
}

// ------------------------------------------------------------------ error
export function errorScreen(c: Ctx): Node[] {
  const S = tr();
  const e = c.st.error;
  if (!e) return [h('div', { class: 'error' })];
  const bridge = rp();
  const ui = c.st.ui;
  const r = e.router;
  const lead = S.errLead[e.code](r.ip, e.waitedSeconds);
  // a router that moved stays on the same subnet: offer the first unsaved device in the same /24
  const net = r.ip.split('.').slice(0, 3).join('.') + '.';
  const found = ui.scan === 'done' ? (c.st.scan ?? []).find((f) => !f.savedId && f.ip !== r.ip && f.ip.startsWith(net)) ?? null : null;
  const scanDone = ui.scan === 'done';
  const tip3 = scanDone && found
    ? { title: S.tip3FoundTitle(found.ip), text: S.tip3FoundText(isolate(r.name)), btn: S.useIp(found.ip), primary: true }
    : scanDone ? { title: S.tip3NoneTitle, text: S.tip3NoneText, btn: S.scanNetwork, primary: false }
    : { title: S.tip3Title, text: S.tip3Text, btn: ui.scan === 'busy' ? S.scanning : S.scanNetwork, primary: false };
  const onTip3 = () => {
    if (found) { if (r.id) bridge.nav.useFoundIp(r.id, found.ip); else bridge.nav.open(found.ip); return; }
    if (ui.scan === 'busy') return;
    runScan(c);
    c.render();
  };
  // the router was reached: power, network and address advice would be wrong
  const broken = e.code === 'bad-response';
  const openHttps = () => bridge.nav.open(`https://${r.ip.includes(':') ? `[${r.ip}]` : r.ip}`);
  const copyReport = () => { void bridge.diagnostics.copyReport().then(() => bridge.overlay.toast({ tone: 'ok', text: tr().tReportCopied })); };
  const tips: { n: string; title: string; text: string; btn?: string; primary?: boolean; act?: () => void }[] = broken ? [
    { n: '1', title: S.badTip1Title, text: S.badTip1Text },
    { n: '2', title: S.badTip2Title, text: S.badTip2Text(r.ip), btn: S.badTip2Btn, act: openHttps },
    { n: '3', title: S.badTip3Title, text: S.badTip3Text, btn: S.copyReport, act: copyReport },
  ] : [
    { n: '1', title: S.tip1Title, text: S.tip1Text },
    { n: '2', title: S.tip2Title, text: S.tip2Text(e.network.wifiName, e.network.subnet, r.ip) },
    { n: '3', ...tip3, act: onTip3 },
  ];
  const busy = !broken && ui.scan === 'busy';
  const editRouter = () => bridge.overlay.open(r.id ? { kind: 'routerDialog', routerId: r.id } : { kind: 'routerDialog', routerId: null, prefill: { ip: r.ip } });
  return [h('div', { class: 'error', 'data-scroll': 'error' },
    h('div', { class: 'err-card glass', role: 'alert' },
      h('div', { class: 'err-art' }, h('img', { src: iconSrc(r.icon), alt: '' }), h('span', { class: 'err-x' }, icon('close', 16, 3))),
      h('h1', null, broken ? S.badTitle(isolate(r.name)) : S.cantReach(isolate(r.name))),
      h('p', { class: 'lead' }, lead),
      h('div', { class: 'tips' }, tips.map((t) =>
        h('div', { class: ['tip', t.n === '3' && found && 'found'] },
          h('span', { class: 'n' }, t.n),
          h('span', { class: 't' }, h('b', null, t.title), h('span', null, t.text)),
          t.btn ? h('button', { class: ['tip-btn', t.primary && 'primary'], onClick: t.act, 'aria-busy': busy ? 'true' : null },
            busy && !found ? icon('spinner', 13, 3, { class: 'spin' }) : null, t.btn) : null))),
      h('div', { class: 'err-actions' },
        h('button', { class: 'btn-primary', onClick: () => bridge.nav.reload() }, icon('reload', 15, 2.4), S.tryAgain),
        h('button', { class: 'btn-secondary', onClick: editRouter }, S.editRouter),
        h('span', { class: 'grow' }),
        h('button', { class: 'details-btn', 'aria-expanded': String(!!ui.details), onClick: () => { ui.details = !ui.details; c.render(); } }, ui.details ? S.hideDetails : S.details)),
      ui.details ? h('div', { class: 'tech' },
        broken ? S.techLineBad(e.technical.error, r.ip, e.waitedSeconds) : S.techLine1(e.technical.error, r.ip, e.technical.portsTried, e.waitedSeconds), h('br'),
        S.techLine2(e.network.pcIp, e.network.wifiName, e.network.gateway),
        e.technical.tlsAttempts.length ? [h('br'), S.techTried(e.technical.tlsAttempts)] : null) : null))];
}

// ------------------------------------------------------------------ settings
const NAV: { id: SettingsSection; icon: string }[] = [
  { id: 'general', icon: 'gear' }, { id: 'appearance', icon: 'appearance' }, { id: 'security', icon: 'shield' },
  { id: 'signins', icon: 'key' }, { id: 'routers', icon: 'router' }, { id: 'about', icon: 'info' },
];
const SWATCH: Record<ThemeId, [string, string]> = { sky: ['#0A7CC2', '#0F1115'], midnight: ['#0A7CC2', '#081120'], violet: ['#5B3DF5', '#0B0A18'] };
const HERO_GROUPS = ['3D', 'Photo', 'Isometric', 'Drawn'] as const;

function sw(on: boolean, label: string, onClick: () => void, disabled = false): HTMLElement {
  return h('button', { class: 'switch', role: 'switch', 'aria-checked': String(on), 'aria-label': label, disabled, onClick }, h('span'));
}

export function settingsScreen(c: Ctx): Node[] {
  const S = tr();
  const bridge = rp();
  const st = c.st;
  const section = st.route.section ?? 'general';
  const sec = st.settings.security;
  const flip = (k: 'allowLegacyTls' | 'acceptOldCerts' | 'askBeforeSavedSignIn') => () => bridge.settings.set({ security: { [k]: !sec[k] } });

  const securityCard = () => h('div', { class: 'card glass' },
    h('div', { class: 'card-title' }, S.secOldTitle),
    h('div', { class: 'card-sub' }, S.secOldSub),
    (['allowLegacyTls', 'acceptOldCerts', 'strictPublic', 'askBeforeSavedSignIn'] as const).map((k) =>
      h('div', { class: 'set-row' },
        h('span', { class: 't' }, h('b', null, S.secRows[k][0]), h('span', null, S.secRows[k][1])),
        k === 'strictPublic' ? sw(true, S.secRows[k][0], () => undefined, true) : sw(sec[k], S.secRows[k][0], flip(k)))));
  const signinsCard = () => {
    const list = st.routers.filter((r) => r.creds);
    return h('div', { class: 'card glass' },
      h('div', { class: 'card-head' }, h('span', { class: 'card-title' }, S.signinsTitle), h('span', { class: 'note' }, S.signinsNote)),
      list.length ? list.map((r) => h('div', { class: 'signin' },
        h('img', { src: iconSrc(r.icon), alt: '' }),
        h('span', { class: 't' }, h('bdi', null, r.name), ' ', h('span', { dir: 'ltr' }, `· ${r.ip} · ${r.user || 'admin'}`)),
        h('button', { class: 'forget', onClick: () => { void bridge.routers.forgetSignIn(r.id).then(() => bridge.overlay.toast({ tone: 'ok', text: tr().tForgot(isolate(r.name)) })); } }, S.forget)))
        : h('div', { class: 'card-empty' }, S.signinsEmpty));
  };
  // the head of a card that has an icon tile: General's tour card and About's product card
  const iconHead = (title: string, sub: string) => h('div', { class: 'about-head' }, h('span', { class: 'about-icon' }, icon('app', 28, 2)),
    h('span', null, h('div', { class: 'card-title' }, title), h('div', { class: 'card-sub' }, sub)));
  const languageCard = () => h('div', { class: 'card glass' },
    h('div', { class: 'card-title' }, S.languageTitle),
    h('div', { class: 'card-sub' }, S.languageSub),
    h('div', { class: 'seg', role: 'radiogroup', 'aria-label': S.languageTitle },
      (['system', 'en', 'ar'] as LanguageSetting[]).map((l) =>
        h('button', {
          role: 'radio',
          'aria-checked': String((st.settings.language ?? 'system') === l),
          'data-k': 'lang-' + l,
          'data-testid': 'lang-' + l,
          onClick: () => bridge.settings.set({ language: l }),
        }, S.languageNames[l]))));
  const tourCard = () => h('div', { class: 'card glass' },
    iconHead(S.generalTitle, S.generalSub),
    h('div', { class: 'zoom-row' }, h('button', { class: 'btn-secondary', onClick: () => bridge.nav.showPage('onboarding') }, S.showTour)));
  const zoomCard = () => h('div', { class: 'card glass' },
    h('div', { class: 'card-title' }, S.zoomTitle), h('div', { class: 'card-sub' }, S.zoomSub),
    h('div', { class: 'zoom-row' },
      h('div', { class: 'zoom-grp' },
        h('button', { 'aria-label': S.mm.zoomOut, onClick: () => bridge.settings.set({ zoomPercent: Math.max(50, st.settings.zoomPercent - 10) }) }, '−'),
        h('span', { dir: 'ltr' }, st.settings.zoomPercent + '%'),
        h('button', { 'aria-label': S.mm.zoomIn, onClick: () => bridge.settings.set({ zoomPercent: Math.min(200, st.settings.zoomPercent + 10) }) }, '+'))));
  const appearance = () => [
    h('div', { class: 'card glass' },
      h('div', { class: 'card-title' }, S.appearanceTitle), h('div', { class: 'card-sub' }, S.appearanceSub),
      h('div', { class: 'theme-cards', role: 'radiogroup', 'aria-label': S.appearanceTitle },
        (['sky', 'midnight', 'violet'] as ThemeId[]).map((t) => h('button', { class: 'theme-card', role: 'radio', 'aria-checked': String(st.settings.theme === t), onClick: () => bridge.settings.set({ theme: t }) },
          h('span', { class: 'swatch' }, h('span', { style: { background: SWATCH[t][0] } }), h('span', { style: { background: SWATCH[t][1] } })), S.themeNames[t]))),
      h('div', { class: 'card-title', style: { 'margin-top': '18px', 'font-size': '15px' } }, S.modeTitle),
      h('div', { class: 'seg', role: 'radiogroup', 'aria-label': S.modeTitle },
        (['light', 'dark', 'system'] as const).map((m) => h('button', { role: 'radio', 'aria-checked': String(st.settings.mode === m), onClick: () => bridge.settings.set({ mode: m }) }, S.modeNames[m])))),
    h('div', { class: 'card glass hero-groups' },
      h('div', { class: 'card-title' }, S.heroTitle), h('div', { class: 'card-sub' }, st.info.webgl3d ? S.heroSub : `${S.heroSub} ${S.hero3dOnlyModern}`),
      HERO_GROUPS.map((g) => [h('h4', null, S.heroGroups[g]), h('div', { class: 'hero-grid', role: 'radiogroup', 'aria-label': `${S.heroTitle}: ${S.heroGroups[g]}` },
        CATALOG.filter((it) => it.group === g).map((it) => h('button', { class: 'hero-item', role: 'radio', 'aria-checked': String(st.settings.hero === it.id), 'data-testid': 'hero-' + it.id, onClick: () => bridge.settings.set({ hero: it.id }) },
          it.kind === 'glb' ? h('span', { class: 'b3d' }, '3D') : null,
          h('span', { class: 'th' }, it.kind === 'img' ? h('img', { src: it.src, alt: '' }) : it.kind === 'glb' ? h('img', { src: it.twin, alt: '' }) : c.art('pick-' + it.id, it.id, 'router', 'th-art')),
          h('small', null, catalogTitle(it.id, it.title)))))])),
  ];
  const routersCard = () => h('div', { class: 'card glass' },
    h('div', { class: 'card-title' }, S.routersCardTitle), h('div', { class: 'card-sub' }, S.routersCardSub(st.routers.length)),
    h('div', { class: 'zoom-row' }, h('button', { class: 'btn-secondary', onClick: () => bridge.nav.showPage('routers') }, S.openMyRouters)));
  const channelName = st.info.channel === 'modern' ? 'Modern' : 'Legacy';
  const formatSize = (bytes: number): string =>
    bytes >= 1048576 ? `${(bytes / 1048576).toFixed(1)} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`;
  const updatesCard = () => {
    const upd = st.updater;
    const isInstalled = st.info.installKind === 'installed';
    const isDisabled = upd.status === 'disabled';

    let statusNode: HTMLElement;
    let hintNode: HTMLElement | null = null;
    let progressNode: HTMLElement | null = null;
    const actions: HTMLElement[] = [];

    switch (upd.status) {
      case 'disabled':
        statusNode = h('div', { class: 'upd-status muted', role: 'status', 'data-testid': 'upd-status' }, S.updDisabled);
        break;
      case 'idle':
        statusNode = h('div', { class: 'upd-status', role: 'status', 'data-testid': 'upd-status' }, upd.checkedAt ? S.updUpToDate : S.updIdle);
        actions.push(h('button', { class: 'btn-secondary upd-btn', 'data-testid': 'upd-check', onClick: () => void bridge.updater.checkNow() }, S.updCheckNow));
        break;
      case 'checking':
        statusNode = h('div', { class: 'upd-status', role: 'status', 'data-testid': 'upd-status' }, icon('spinner', 15, 2.6, { class: 'spin' }), S.updChecking);
        actions.push(h('button', { class: 'btn-secondary upd-btn', 'data-testid': 'upd-cancel', onClick: () => bridge.updater.cancel() }, S.cancel));
        break;
      case 'available':
        statusNode = h('div', { class: 'upd-status accent', role: 'status', 'data-testid': 'upd-status' }, S.updAvailable(upd.version, formatSize(upd.size)));
        actions.push(h('button', { class: 'btn-primary upd-btn', 'data-testid': 'upd-download', onClick: () => void bridge.updater.download() }, icon('download', 15, 2.2), S.updDownload));
        if (upd.hasNotes) {
          actions.push(h('button', { class: 'btn-secondary upd-btn', 'data-testid': 'upd-notes', onClick: () => void bridge.updater.openNotes() }, S.updReleaseNotes));
        }
        break;
      case 'downloading':
        statusNode = h('div', { class: 'upd-status', role: 'status', 'data-testid': 'upd-status' }, S.updDownloading(upd.version, upd.pct));
        progressNode = h('div', { class: 'upd-progress', role: 'progressbar', 'aria-valuemin': '0', 'aria-valuemax': '100', 'aria-valuenow': String(upd.pct) },
          h('span', { class: 'upd-progress-fill', style: { width: `${upd.pct}%` } }));
        actions.push(h('button', { class: 'btn-secondary upd-btn', 'data-testid': 'upd-cancel', onClick: () => bridge.updater.cancel() }, S.cancel));
        if (upd.hasNotes) {
          actions.push(h('button', { class: 'btn-secondary upd-btn', 'data-testid': 'upd-notes', onClick: () => void bridge.updater.openNotes() }, S.updReleaseNotes));
        }
        break;
      case 'ready':
        statusNode = h('div', { class: 'upd-status ok', role: 'status', 'data-testid': 'upd-status' },
          icon('check', 15, 2.4), isInstalled ? S.updReadyInstalled(upd.version) : S.updReadyPortable(upd.version));
        if (isInstalled) {
          actions.push(h('button', { class: 'btn-primary upd-btn', 'data-testid': 'upd-apply', onClick: () => void bridge.updater.apply() }, S.updRestart));
        } else {
          hintNode = h('div', { class: 'upd-hint' }, S.updPortableHint);
          actions.push(h('button', { class: 'btn-primary upd-btn', 'data-testid': 'upd-reveal', onClick: () => void bridge.updater.reveal() }, S.updShowInFolder));
        }
        if (upd.hasNotes) {
          actions.push(h('button', { class: 'btn-secondary upd-btn', 'data-testid': 'upd-notes', onClick: () => void bridge.updater.openNotes() }, S.updReleaseNotes));
        }
        break;
      case 'error': {
        const errText = upd.code === 'tls' ? S.updErrorTls
          : upd.code === 'verify' ? S.updErrorVerify
          : upd.code === 'io' ? S.updErrorIo
          : upd.code === 'apply' ? S.updErrorApply
          : S.updErrorNetwork;
        statusNode = h('div', { class: 'upd-status bad', role: 'alert', 'data-testid': 'upd-status' }, errText);
        actions.push(h('button', { class: 'btn-secondary upd-btn', 'data-testid': 'upd-check', onClick: () => void bridge.updater.checkNow() }, S.updCheckNow));
        if (upd.canOpenReleases) {
          actions.push(h('button', { class: 'btn-secondary upd-btn', 'data-testid': 'upd-notes', onClick: () => void bridge.updater.openNotes() }, upd.hasNotes ? S.updReleaseNotes : S.updOpenReleases));
        }
        break;
      }
    }

    return h('div', { class: 'card glass', 'data-testid': 'updates-card' },
      h('div', { class: 'card-title' }, S.updTitle),
      h('div', { class: 'card-sub' }, S.aboutVersion(st.info.version, channelName, S.installKinds[st.info.installKind])),
      statusNode,
      progressNode,
      hintNode,
      actions.length ? h('div', { class: 'upd-actions' }, actions) : null,
      h('div', { class: 'set-row' },
        h('span', { class: 't' }, h('b', null, S.updAutoTitle), h('span', null, S.updAutoSub)),
        sw(st.settings.autoCheckUpdates, S.updAutoTitle, () => void bridge.settings.set({ autoCheckUpdates: !st.settings.autoCheckUpdates }), isDisabled)));
  };
  const about = () => [
    h('div', { class: 'card glass' },
      iconHead(S.aboutTitle, S.aboutVersion(st.info.version, channelName, S.installKinds[st.info.installKind])),
      h('div', { class: 'card-sub', style: { 'margin-top': '12px' } }, S.aboutLead),
      h('div', { class: 'about-versions' }, S.aboutRuntime(st.info.electron, st.info.chromium, channelName))),
    updatesCard(),
    h('div', { class: 'card glass author' },
      h('img', { class: 'avatar', src: 'assets/author.png', alt: '', width: '88', height: '88' }),
      h('div', { class: 'author-text' },
        h('span', null, S.createdBy),
        h('div', { class: 'author-links' },
          h('button', { class: 'author-link', title: 'GitHub', 'aria-label': 'GitHub', onClick: () => void bridge.app.openLink('github') }, icon('github', 16), 'GitHub'),
          h('button', { class: 'author-link', title: 'LinkedIn', 'aria-label': 'LinkedIn', onClick: () => void bridge.app.openLink('linkedin') }, icon('linkedin', 16), 'LinkedIn')))),
  ];
  const body: Record<SettingsSection, () => Node[]> = {
    general: () => [languageCard(), tourCard(), zoomCard()],
    appearance,
    security: () => [securityCard()],
    signins: () => [signinsCard()],
    routers: () => [routersCard()],
    about,
  };
  return [h('div', { class: 'settings', 'data-scroll': 'settings-page-' + section },
    h('nav', { class: 'set-nav', 'aria-label': S.settingsTitle },
      h('h1', null, S.settingsTitle),
      NAV.map((n) => h('button', { class: ['set-item', section === n.id && 'on'], 'aria-current': section === n.id ? 'page' : null, onClick: () => bridge.nav.showPage('settings', 'current', n.id) },
        icon(n.icon, 16, 2), S.sec[n.id]))),
    h('div', { class: 'set-body', 'data-scroll': 'settings-' + section }, body[section]()))];
}

// ------------------------------------------------------------------ onboarding
export function onboardingScreen(c: Ctx): Node[] {
  const S = tr();
  const bridge = rp();
  const ui = c.st.ui;
  const step: number = ui.step ?? 1;
  ui.sel ??= 0;
  ui.name ??= S.defaultRouterName;
  ui.icon ??= 'white2c';
  const found = (c.st.scan ?? []).slice(0, 3);
  const typed = (ui.obIp ?? '').trim();
  const chosenIp = typed || (found[ui.sel]?.ip ?? '');
  const savedAt = (ip: string) => c.st.routers.find((r) => r.ip === ip);
  // step 3 with a device that is saved already: there is nothing left to save, so it opens from here
  const known = step === 3 ? savedAt(chosenIp) : undefined;
  const leave = (open: () => void) => { void bridge.settings.set({ onboardingDone: true }); open(); };
  // "Skip" leads to the saving step, so it goes nowhere near it when the chosen device is saved already
  const skip = () => { if (savedAt(chosenIp)) leave(() => bridge.nav.showPage('start')); else go(4); };
  const go = (n: number) => { ui.step = n; ui.err = ''; c.render(); };
  if (step === 3 && !ui.scan) runScan(c);
  const scanning = ui.scan === 'busy';
  const rescan = () => { ui.sel = 0; runScan(c); c.render(); };
  const finish = async () => {
    const SNow = tr();
    const draft: RouterDraft = { name: (ui.name ?? '').trim() || chosenIp, ip: chosenIp, icon: ui.icon, rememberSignIn: !!ui.creds, user: ui.creds ? ui.user ?? '' : undefined, password: ui.creds ? ui.pass ?? '' : undefined };
    if (!isIPv4(chosenIp)) { ui.err = SNow.errIp; c.render(); return; }
    if (ui.saving) return; // saving takes a moment in the app: a second click must not add a second router
    ui.saving = true;
    const res = await bridge.routers.save(draft);
    ui.saving = false;
    if (!res.ok) { ui.err = res.message; c.render(); return; }
    ui.pass = '';
    ui.savedName = res.router.name;
    ui.savedId = res.router.id;
    void bridge.settings.set({ onboardingDone: true });
    go(5);
    window.setTimeout(() => { if (c.st.ui === ui && c.st.route.page === 'onboarding' && ui.step === 5) bridge.nav.openRouter(res.router.id); }, 2600);
  };
  const next = () => {
    if (known) leave(() => bridge.nav.openRouter(known.id));
    else if (step < 4) go(step + 1);
    else if (step === 4) void finish();
    else if (ui.savedId) bridge.nav.openRouter(ui.savedId);
  };

  let body: Node[];
  if (step === 1) {
    const fic = ['featOld', 'featLocal', 'featRemember'];
    body = [h('h1', { class: 'big' }, S.ob1Title), h('p', { class: 'lead w1' }, S.ob1Lead),
      h('div', { class: 'feats' }, S.obFeatures.map(([t, x], i) => h('div', { class: 'feat' }, h('span', { class: 'i' }, icon(fic[i], 18, 2)), h('b', null, t), h('span', null, x))))];
  } else if (step === 2) {
    body = [h('h1', null, S.ob2Title), h('p', { class: 'lead' }, S.ob2Lead),
      h('div', { class: 'why' },
        h('div', { class: 'why-card' }, h('div', { class: 'why-head' }, S.ob2Browsers),
          h('div', { class: 'why-body' }, h('span', { class: 'why-ic' }, icon('close', 16, 2.6)), h('span', { class: 'why-t' }, h('b', null, S.ob2Fail), h('code', { dir: 'ltr' }, S.ob2Code)))),
        h('div', { class: 'why-card good' }, h('div', { class: 'why-head' }, icon('app', 15, 2), S.appName),
          h('div', { class: 'why-body' }, h('span', { class: 'why-ic' }, icon('check', 17, 2.6)), h('span', { class: 'why-t' }, h('b', null, S.ob2Ok), h('span', null, S.ob2OkSub)))))];
  } else if (step === 3) {
    body = [h('h1', null, S.ob3Title), h('p', { class: 'lead' }, S.ob3Lead),
      h('div', { class: 'found-list', role: 'radiogroup', 'aria-label': S.ob3Title },
        scanning ? h('div', { class: 'found-note' }, icon('spinner', 16, 2.6, { class: 'spin' }), S.ob3Scanning)
        : found.length ? found.map((f, i) =>
            h('button', { class: 'found-row', role: 'radio', 'aria-checked': String(!typed && ui.sel === i), 'data-k': 'ob-found-' + f.ip, onClick: () => { ui.sel = i; ui.obIp = ''; c.render(); } },
              h('span', { class: 'radio' }), h('span', { class: 'ip', dir: 'ltr' }, f.ip), h('span', { class: 'nm', dir: 'auto' }, savedFor(c.st, f)?.name ?? f.label ?? ''), f.tls ? h('span', { class: 'bd', dir: 'ltr' }, f.tls) : null))
        : h('div', { class: 'found-note' }, S.ob3None)),
      h('div', { class: 'type-ip' },
        h('div', { class: 'type-head' },
          h('label', { class: 'lbl', for: 'ob-ip' }, S.ob3Type),
          h('button', { class: 'chip find-btn rescan', disabled: scanning, 'data-k': 'ob-rescan', onClick: rescan },
            scanning ? icon('spinner', 13, 3, { class: 'spin' }) : icon('reload', 13, 2.4), scanning ? S.scanning : S.scanAgain)),
        h('input', { id: 'ob-ip', class: 'field sm', dir: 'ltr', placeholder: S.ipExamplePh, value: ui.obIp ?? '', 'data-k': 'ob-ip',
          onInput: (e: Event) => {
            ui.obIp = (e.target as HTMLInputElement).value;
            // redraw only when the typed text changes what is selected or what the main button does
            const now = ui.obIp.trim();
            if (!!now !== !!typed || savedAt(now || (found[ui.sel]?.ip ?? ''))?.id !== known?.id) c.render();
          } }))];
  } else if (step === 4) {
    body = [h('h1', null, S.ob4Title), h('p', { class: 'lead', style: { 'margin-top': '8px' } }, S.ob4Lead),
      h('div', { class: 'save-row' },
        h('label', null, h('span', { class: 'lbl' }, S.name), h('input', { class: 'field', dir: 'auto', value: ui.name, placeholder: S.defaultRouterName, 'data-k': 'ob-name', onInput: (e: Event) => { ui.name = (e.target as HTMLInputElement).value; } })),
        h('span', { class: 'ip-pill', dir: chosenIp ? 'ltr' : null }, chosenIp || S.ob4NoIp),
        h('span', { class: 'icon-row', role: 'radiogroup', 'aria-label': S.icon }, ['white2c', 'black3e', 'setA3', 'setA6', 'setB1', 'graphite3'].map((id) =>
          h('button', { class: 'icon-pick', role: 'radio', 'aria-checked': String(ui.icon === id), 'aria-label': S.iconLabel(id), onClick: () => { ui.icon = id; c.render(); } }, h('img', { src: iconSrc(id), alt: '' }))))),
      h('div', { class: 'creds' },
        h('div', { class: 'creds-head' }, sw(!!ui.creds, S.rememberSignInFor, () => { ui.creds = !ui.creds; c.render(); }),
          h('span', { class: 't' }, h('b', null, S.rememberSignInFor), h('span', null, S.rememberNote))),
        ui.creds ? h('div', { class: 'creds-fields' },
          h('input', { class: 'field sm', 'aria-label': S.username, placeholder: S.usernamePh, autocomplete: 'off', value: ui.user ?? '', 'data-k': 'ob-user', onInput: (e: Event) => { ui.user = (e.target as HTMLInputElement).value; } }),
          h('input', { class: 'field sm', type: 'password', 'aria-label': S.password, placeholder: S.password, autocomplete: 'off', value: ui.pass ?? '', 'data-k': 'ob-pass', onInput: (e: Event) => { ui.pass = (e.target as HTMLInputElement).value; } })) : null)];
  } else {
    body = [h('div', { class: 'onb-done' }, h('span', { class: 'done-ic' }, icon('check', 28, 2.6)), h('h1', null, S.ob5Title), h('p', { class: 'lead' }, S.ob5Lead(ui.savedName ?? S.routerTabFallback)))];
  }

  return [h('div', { class: 'onb', 'data-scroll': 'onb-' + step },
    h('div', { class: 'onb-card glass' },
      h('div', { class: 'onb-glow', 'aria-hidden': 'true' }),
      c.art('hero', c.st.settings.hero, 'hero', 'onb-hero'),
      h('div', { class: 'onb-step' }, step <= 4 ? S.stepOf(step) : S.done),
      h('button', { class: 'onb-skip', style: { visibility: step <= 3 ? 'visible' : 'hidden' }, onClick: skip }, S.skip),
      h('div', { class: 'onb-body', 'aria-live': 'polite' }, body),
      h('div', { class: 'onb-nav' },
        h('button', { class: ['btn-secondary', !(step > 1 && step < 5) && 'hidden'], onClick: () => go(Math.max(1, step - 1)) }, S.back),
        ui.err ? h('span', { class: 'dlg-actions' }, h('span', { class: 'err', role: 'alert' }, ui.err))
          : h('div', { class: 'dots', 'aria-hidden': 'true' }, [1, 2, 3, 4].map((n) => h('span', { class: [n <= step && 'reached', n === Math.min(step, 4) && 'now'] }))),
        h('button', { class: 'btn-primary onb-next', onClick: next },
          h('span', { class: 't' }, known ? S.obOpenSaved(isolate(known.name)) : S.obNext[step - 1]), icon('arrow', 16, 2.2))))), footer()];
}
