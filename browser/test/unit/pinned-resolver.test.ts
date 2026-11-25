import { describe, it, expect } from 'vitest';
import { createPinnedResolver, resolveScope, type Resolver } from '../../src/main/scope-policy.ts';

describe('createPinnedResolver (DNS pinning shared by webRequest and proxy)', () => {
  it('a rebinding name keeps its FIRST answer, so both layers see the same scope', async () => {
    let calls = 0;
    // Attacker DNS: private on the first lookup, public afterwards.
    const rebinding: Resolver = async () => (calls++ === 0 ? [{ address: '192.168.1.1', family: 4 }] : [{ address: '93.184.216.34', family: 4 }]);
    const pinned = createPinnedResolver(rebinding);
    const first = await resolveScope('evil.example', { testMode: false, resolver: pinned });
    const second = await resolveScope('EVIL.example.', { testMode: false, resolver: pinned });
    expect(first.kind).toBe('private');
    expect(second.kind).toBe('private');
    expect(second.ip).toBe('192.168.1.1');
    expect(calls).toBe(1);
  });

  it('concurrent lookups share one query', async () => {
    let calls = 0;
    const slow: Resolver = () => new Promise((r) => { calls++; setTimeout(() => r([{ address: '10.0.0.1', family: 4 }]), 10); });
    const pinned = createPinnedResolver(slow);
    await Promise.all([pinned('router.home'), pinned('router.home'), pinned('Router.Home')]);
    expect(calls).toBe(1);
  });

  it('failures are not pinned', async () => {
    let calls = 0;
    const flaky: Resolver = async () => {
      if (calls++ === 0) throw Object.assign(new Error('ENOTFOUND'), { code: 'ENOTFOUND' });
      return [{ address: '10.0.0.1', family: 4 }];
    };
    const pinned = createPinnedResolver(flaky);
    expect((await resolveScope('router.lan', { testMode: false, resolver: pinned })).kind).toBe('blocked');
    expect((await resolveScope('router.lan', { testMode: false, resolver: pinned })).kind).toBe('private');
  });
});
