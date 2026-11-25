import { describe, it, expect } from 'vitest';
import { classifyAddress, classifyHostSync, decideScope, resolveScope, normalizeHost } from '../../src/main/scope-policy.ts';

const cls = (ip: string) => classifyAddress(ip)?.cls;

describe('classifyAddress IPv4', () => {
  it.each([
    ['10.0.0.0', 'private'],
    ['10.255.255.255', 'private'],
    ['172.15.255.255', 'public'],
    ['172.16.0.0', 'private'],
    ['172.31.255.255', 'private'],
    ['172.32.0.0', 'public'],
    ['192.167.255.255', 'public'],
    ['192.168.0.1', 'private'],
    ['192.168.1.250', 'private'],
    ['192.169.0.0', 'public'],
    ['100.63.255.255', 'public'],
    ['100.64.0.0', 'private'],
    ['100.127.255.255', 'private'],
    ['100.128.0.0', 'public'],
    ['127.0.0.1', 'loopback'],
    ['127.255.255.254', 'loopback'],
    ['169.254.10.10', 'blocked'],
    ['0.0.0.0', 'blocked'],
    ['224.0.0.1', 'blocked'],
    ['255.255.255.255', 'blocked'],
    ['203.0.113.5', 'blocked'],
    ['93.184.216.34', 'public'],
    ['8.8.8.8', 'public'],
  ])('%s -> %s', (ip, expected) => {
    expect(cls(ip)).toBe(expected);
  });
});

describe('classifyAddress IPv6', () => {
  it.each([
    ['::1', 'loopback'],
    ['::', 'blocked'],
    ['fd00::1', 'private'],
    ['fc00::1', 'private'],
    ['fe80::1', 'blocked'],
    ['fe80::1%eth0', 'blocked'],
    ['ff02::1', 'blocked'],
    ['2001:4860:4860::8888', 'public'],
    ['2001:db8::1', 'blocked'],
    ['2002:c0a8:0101::1', 'blocked'], // 6to4 embedding 192.168.1.1
    ['64:ff9b::c0a8:101', 'blocked'], // NAT64 embedding 192.168.1.1
    ['::ffff:192.168.1.1', 'private'],
    ['::ffff:c0a8:0101', 'private'], // hex form of the same mapped address
    ['::ffff:127.0.0.1', 'loopback'],
    ['::ffff:8.8.8.8', 'public'],
    ['::ffff:169.254.1.1', 'blocked'],
    ['::192.168.1.1', 'blocked'], // deprecated IPv4-compatible form
    ['[fd12:3456::1]', 'private'],
  ])('%s -> %s', (ip, expected) => {
    expect(cls(ip)).toBe(expected);
  });

  it('collapses IPv4-mapped addresses to dotted quad', () => {
    expect(classifyAddress('::ffff:c0a8:0101')).toMatchObject({ ip: '192.168.1.1', family: 4 });
  });

  it('returns null for non-literals', () => {
    expect(classifyAddress('router.home')).toBeNull();
    expect(classifyAddress('300.1.1.1')).toBeNull();
  });
});

describe('decideScope', () => {
  const a = (ip: string) => classifyAddress(ip)!;
  it('treats loopback as out of scope in production and in scope in test mode', () => {
    expect(decideScope([a('127.0.0.1')], false)).toMatchObject({ kind: 'blocked', reason: 'loopback-not-allowed' });
    expect(decideScope([a('127.0.0.1')], true)).toMatchObject({ kind: 'private', ip: '127.0.0.1' });
  });
  it('refuses mixed public/private answers', () => {
    expect(decideScope([a('93.184.216.34'), a('192.168.1.1')], false)).toMatchObject({
      kind: 'blocked',
      reason: 'mixed-answers',
    });
  });
  it('refuses mixed private/blocked answers', () => {
    expect(decideScope([a('192.168.1.1'), a('169.254.1.1')], false).kind).toBe('blocked');
  });
  it('prefers IPv4 for private answers', () => {
    const d = decideScope([a('fd00::5'), a('192.168.1.5')], false);
    expect(d).toMatchObject({ kind: 'private', ip: '192.168.1.5', family: 4 });
  });
  it('empty answer set is blocked', () => {
    expect(decideScope([], false).kind).toBe('blocked');
  });
});

describe('resolveScope', () => {
  it('resolves once and classifies by the answers, not the name', async () => {
    let calls = 0;
    const resolver = async () => {
      calls++;
      return [{ address: '93.184.216.34', family: 4 }];
    };
    const d = await resolveScope('router.home', { testMode: false, resolver });
    expect(d).toMatchObject({ kind: 'public', ip: '93.184.216.34' });
    expect(calls).toBe(1);
  });
  it('skips DNS for literals', async () => {
    const resolver = async () => {
      throw new Error('must not be called');
    };
    expect((await resolveScope('192.168.1.1', { testMode: false, resolver })).kind).toBe('private');
    expect((await resolveScope('[fd00::1]', { testMode: false, resolver })).kind).toBe('private');
  });
  it('maps resolver failure to blocked', async () => {
    const resolver = async () => {
      throw Object.assign(new Error('nx'), { code: 'ENOTFOUND' });
    };
    expect(await resolveScope('nope.invalid', { testMode: false, resolver })).toMatchObject({
      kind: 'blocked',
      reason: 'dns-failure:ENOTFOUND',
    });
  });
  it('legacy numeric forms the OS resolver might expand are classified by their answer', async () => {
    const resolver = async () => [{ address: '127.0.0.1', family: 4 }]; // e.g. getaddrinfo("127.1")
    expect((await resolveScope('127.1', { testMode: false, resolver })).kind).toBe('blocked');
  });
});

describe('classifyHostSync / normalizeHost', () => {
  it('is unknown for DNS names, decisive for literals', () => {
    expect(classifyHostSync('router.home', false)).toBe('unknown');
    expect(classifyHostSync('192.168.1.1', false)).toBe('private');
    expect(classifyHostSync('8.8.8.8', false)).toBe('public');
    expect(classifyHostSync('127.0.0.1', false)).toBe('blocked');
    expect(classifyHostSync('127.0.0.1', true)).toBe('private');
  });
  it('normalizes brackets, case and trailing dot', () => {
    expect(normalizeHost('[FD00::1]')).toBe('fd00::1');
    expect(normalizeHost('Router.Home.')).toBe('router.home');
  });
});
