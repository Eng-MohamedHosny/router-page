/** ipc-guard: sender identity and per-role method rules; the preload surface per role. */
import { describe, it, expect } from 'vitest';
import { ROLE_API, type UiRole } from '../../src/shared/contract.ts';
import { isMethodAllowed, ViewRegistry } from '../../src/main/ipc-guard.ts';
import { allMethods, INVOKE, isEvent, roleHas } from '../../src/preload/api.ts';

const ROLES: UiRole[] = ['chrome', 'page', 'overlay'];

describe('ViewRegistry', () => {
  const frame = (url: string, routingId = 1) => ({ processId: 7, routingId, url });
  const registry = () => {
    const contents = { mainFrame: frame('file:///app/ui/page.html') };
    const r = new ViewRegistry();
    r.register(contents, { role: 'page', windowId: 1, fileUrl: 'file:///app/ui/page.html' });
    return { r, contents };
  };

  it('accepts the main frame of a registered view showing its own file', () => {
    const { r, contents } = registry();
    expect(r.identify({ sender: contents, senderFrame: frame('file:///app/ui/page.html#x') })).toMatchObject({ role: 'page', windowId: 1 });
  });

  it('rejects unknown contents, sub-frames, other URLs, a missing frame and an unregistered view', () => {
    const { r, contents } = registry();
    expect(r.identify({ sender: {}, senderFrame: frame('file:///app/ui/page.html') })).toBeNull();
    expect(r.identify({ sender: contents, senderFrame: frame('file:///app/ui/page.html', 2) })).toBeNull();
    expect(r.identify({ sender: contents, senderFrame: frame('file:///app/ui/overlay.html') })).toBeNull();
    expect(r.identify({ sender: contents, senderFrame: frame('https://192.168.1.1/') })).toBeNull();
    expect(r.identify({ sender: contents, senderFrame: null })).toBeNull();
    r.unregister(contents);
    expect(r.identify({ sender: contents, senderFrame: frame('file:///app/ui/page.html') })).toBeNull();
  });
});

describe('isMethodAllowed', () => {
  it('follows ROLE_API: cross-role calls are rejected', () => {
    const cases: [UiRole, string, boolean][] = [
      ['chrome', 'routers.save', false],
      ['page', 'routers.save', true],
      ['overlay', 'routers.save', true],
      ['page', 'routers.remove', false],
      ['chrome', 'overlay.onOpenChange', true],
      ['page', 'overlay.onOpenChange', false],
      ['overlay', 'overlay.onOpenChange', false],
      ['page', 'browser.help', false],
      ['chrome', 'routers.remove', false],
      ['page', 'network.scan', true],
      ['overlay', 'network.scan', false],
      ['chrome', 'window.close', true],
      ['page', 'window.close', false],
      ['overlay', 'window.close', false],
      ['page', 'overlay.respondSignIn', false],
      ['chrome', 'overlay.respondSignIn', false],
      ['overlay', 'overlay.respondSignIn', true],
      ['page', 'browser.exit', false],
      ['page', 'nav.useFoundIp', true],
      ['overlay', 'nav.useFoundIp', false],
      ['chrome', 'nav.openRouter', false],
      ['chrome', 'diagnostics.copyReport', false],
      ['chrome', 'updater.getState', true],
      ['chrome', 'updater.onChange', true],
      ['chrome', 'updater.checkNow', false],
      ['chrome', 'updater.download', false],
      ['chrome', 'updater.apply', false],
      ['chrome', 'updater.reveal', false],
      ['chrome', 'updater.openNotes', false],
      ['page', 'updater.getState', true],
      ['page', 'updater.onChange', true],
      ['page', 'updater.checkNow', true],
      ['page', 'updater.download', true],
      ['page', 'updater.cancel', true],
      ['page', 'updater.apply', true],
      ['page', 'updater.reveal', true],
      ['page', 'updater.openNotes', true],
      ['overlay', 'updater.getState', false],
      ['overlay', 'updater.onChange', false],
      ['overlay', 'updater.checkNow', false],
      ['page', '__proto__.x', false],
    ];
    for (const [role, method, allowed] of cases) expect(isMethodAllowed(role, method), `${role} ${method}`).toBe(allowed);
    expect(isMethodAllowed('nobody' as UiRole, 'app.info')).toBe(false);
  });

  it('settings.set: appearance-only for chrome and overlay, everything for the page', () => {
    for (const role of ['chrome', 'overlay'] as const) {
      expect(isMethodAllowed(role, 'settings.set', [{ theme: 'sky', mode: 'dark', zoomPercent: 90 }])).toBe(true);
      expect(isMethodAllowed(role, 'settings.set', [{ hero: 'white2c' }])).toBe(true);
      expect(isMethodAllowed(role, 'settings.set', [{ hero: 'white2c', security: {} }])).toBe(false);
      expect(isMethodAllowed(role, 'settings.set', [{ security: { allowLegacyTls: false } }])).toBe(false);
      expect(isMethodAllowed(role, 'settings.set', [{ theme: 'sky', security: {} }])).toBe(false);
      expect(isMethodAllowed(role, 'settings.set', [{ onboardingDone: true }])).toBe(false);
      expect(isMethodAllowed(role, 'settings.set', [{ autoCheckUpdates: false }])).toBe(false);
      expect(isMethodAllowed(role, 'settings.set', [])).toBe(false);
      expect(isMethodAllowed(role, 'settings.set', ['x'])).toBe(false);
    }
    expect(isMethodAllowed('page', 'settings.set', [{ security: { allowLegacyTls: false } }])).toBe(true);
    expect(isMethodAllowed('page', 'settings.set', [{ autoCheckUpdates: false }])).toBe(true);
  });

  it('overlay.open: only the kinds of the role; confirmSignIn and toast can be opened by nobody', () => {
    const open = (role: UiRole, kind: string) => isMethodAllowed(role, 'overlay.open', [{ kind }]);
    expect(open('chrome', 'mainMenu')).toBe(true);
    expect(open('chrome', 'diagnostics')).toBe(true);
    expect(open('chrome', 'routerDialog')).toBe(false);
    expect(open('page', 'routerMenu')).toBe(true);
    expect(open('page', 'routerDialog')).toBe(true);
    expect(open('page', 'mainMenu')).toBe(false);
    expect(open('overlay', 'routerDialog')).toBe(true);
    expect(open('overlay', 'mainMenu')).toBe(false);
    for (const role of ROLES) {
      expect(open(role, 'confirmSignIn')).toBe(false);
      expect(open(role, 'toast')).toBe(false);
      expect(isMethodAllowed(role, 'overlay.open', [])).toBe(false);
    }
  });
});

describe('the preload surface', () => {
  const methods = allMethods();

  it('covers every ROLE_API entry (the table matches the contract)', () => {
    for (const role of ROLES) {
      for (const entry of ROLE_API[role]) expect(methods, `${role}: ${entry}`).toContain(entry.split(':')[0]);
    }
  });

  it('gives each role only its own methods', () => {
    const surface = (role: UiRole) => methods.filter((m) => roleHas(role, m));
    expect(surface('chrome')).not.toContain('routers.save');
    expect(surface('page')).not.toContain('find.query');
    expect(surface('overlay')).not.toContain('screen.onRoute');
    for (const role of ROLES) {
      for (const method of surface(role)) {
        const args = method === 'settings.set' ? [{}] : method === 'overlay.open' ? [{ kind: role === 'chrome' ? 'mainMenu' : 'routerDialog' }] : [];
        expect(isMethodAllowed(role, method, args), `${role} ${method}`).toBe(true);
      }
    }
  });

  it('request/response methods are real contract methods, none of them an event', () => {
    for (const m of INVOKE) {
      expect(methods).toContain(m);
      expect(isEvent(m)).toBe(false);
    }
  });
});
