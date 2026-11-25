import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { EventEmitter } from 'node:events';
import type tls from 'node:tls';
import { connectWithLadder, LadderCache, LadderError, RUNGS, isProtocolVersionAlert } from '../../src/main/tls-ladder.ts';

/** Scriptable stand-in for tls.connect: each call pops the next behaviour. */
type Behaviour = 'ok' | 'hang' | { error: string; code?: string };

function fakeTls(script: Behaviour[]) {
  const calls: tls.ConnectionOptions[] = [];
  const connect = ((options: tls.ConnectionOptions) => {
    calls.push(options);
    const b = script.shift() ?? 'hang';
    const s = new EventEmitter() as EventEmitter & Record<string, unknown>;
    s.destroy = vi.fn();
    s.getProtocol = () => 'TLSv1.1';
    s.getCipher = () => ({ name: 'AES256-SHA' });
    s.getPeerCertificate = () => ({});
    s.authorizationError = 'CERT_HAS_EXPIRED';
    queueMicrotask(() => {
      if (b === 'ok') s.emit('secureConnect');
      else if (b !== 'hang') s.emit('error', Object.assign(new Error(b.error), { code: b.code }));
    });
    return s as unknown as tls.TLSSocket;
  }) as unknown as typeof tls.connect;
  return { connect, calls };
}

const target = { ip: '192.168.1.250', port: 443, hostname: '192.168.1.250' };

describe('TLS ladder', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('rung 1 wins immediately and is cached per (ip, port)', async () => {
    const cache = new LadderCache();
    const { connect, calls } = fakeTls(['ok']);
    const r = await connectWithLadder(target, { tlsConnect: connect, cache });
    expect(r.info).toMatchObject({ rung: 1, protocol: 'TLSv1.1', cipher: 'AES256-SHA', fromCache: false });
    expect(calls).toHaveLength(1);
    expect(calls[0]).toMatchObject({ host: '192.168.1.250', port: 443, minVersion: 'TLSv1', maxVersion: 'TLSv1.2', rejectUnauthorized: false });
    expect(cache.get('192.168.1.250', 443)).toBe(1);
    expect(cache.get('192.168.1.250', 8443)).toBeUndefined();
  });

  it('times out a silent rung after 3 s and falls to the next', async () => {
    const { connect, calls } = fakeTls(['hang', 'ok']);
    const p = connectWithLadder(target, { tlsConnect: connect, cache: new LadderCache() });
    await vi.advanceTimersByTimeAsync(2999);
    expect(calls).toHaveLength(1); // still waiting on rung 1
    await vi.advanceTimersByTimeAsync(2);
    const r = await p;
    expect(calls).toHaveLength(2);
    expect(calls[1]).toMatchObject({ minVersion: 'TLSv1', maxVersion: 'TLSv1' });
    expect(r.info.rung).toBe(2);
    expect(r.info.attempts.map((a) => [a.rung, a.ok, a.timedOut ?? false])).toEqual([
      [1, false, true],
      [2, true, false],
    ]);
  });

  it('walks 1 -> 2 -> 3 and uses the compact cipher list on rung 3', async () => {
    const { connect, calls } = fakeTls(['hang', 'hang', 'ok']);
    const p = connectWithLadder({ ...target, hostname: 'router.home' }, { tlsConnect: connect, cache: new LadderCache() });
    await vi.advanceTimersByTimeAsync(3001);
    await vi.advanceTimersByTimeAsync(3001);
    const r = await p;
    expect(r.info.rung).toBe(3);
    expect(calls[2]).toMatchObject({ ciphers: 'AES256-SHA:AES128-SHA:DES-CBC3-SHA', maxVersion: 'TLSv1' });
  });

  it('tries rung 4 (TLS 1.2-1.3) only after an explicit protocol_version alert on rung 1', async () => {
    const alert = { error: 'error:10000438:SSL routines:OPENSSL_internal:TLSV1_ALERT_PROTOCOL_VERSION', code: 'ERR_SSL_TLSV1_ALERT_PROTOCOL_VERSION' };
    const { connect, calls } = fakeTls([alert, 'ok']);
    const r = await connectWithLadder(target, { tlsConnect: connect, cache: new LadderCache() });
    expect(r.info.rung).toBe(4);
    expect(calls[1]).toMatchObject({ minVersion: 'TLSv1.2', maxVersion: 'TLSv1.3' });
  });

  it('does NOT try rung 4 after an ordinary failure', async () => {
    const { connect, calls } = fakeTls([{ error: 'ECONNRESET' }, { error: 'ECONNRESET' }, { error: 'ECONNRESET' }]);
    await expect(connectWithLadder(target, { tlsConnect: connect, cache: new LadderCache() })).rejects.toBeInstanceOf(LadderError);
    expect(calls.map((c) => c.maxVersion)).toEqual(['TLSv1.2', 'TLSv1', 'TLSv1']);
  });

  it('reports every attempt when the whole ladder fails', async () => {
    const { connect } = fakeTls([{ error: 'boom1' }, { error: 'boom2' }, { error: 'boom3' }]);
    const err = await connectWithLadder(target, { tlsConnect: connect, cache: new LadderCache() }).catch((e) => e);
    expect(err).toBeInstanceOf(LadderError);
    expect(err.attempts.map((a: { rung: number; error: string }) => [a.rung, a.error])).toEqual([
      [1, 'boom1'],
      [2, 'boom2'],
      [3, 'boom3'],
    ]);
  });

  it('tries the cached rung first; a stale cache entry is dropped and the ladder restarts', async () => {
    const cache = new LadderCache();
    cache.set(target.ip, target.port, 2);
    const first = fakeTls(['ok']);
    const r1 = await connectWithLadder(target, { tlsConnect: first.connect, cache });
    expect(r1.info).toMatchObject({ rung: 2, fromCache: true });
    expect(first.calls).toHaveLength(1);

    const second = fakeTls([{ error: 'reset' }, 'ok']); // cached rung 2 fails, rung 1 then succeeds
    const r2 = await connectWithLadder(target, { tlsConnect: second.connect, cache });
    expect(r2.info.rung).toBe(1);
    expect(second.calls.map((c) => c.maxVersion)).toEqual(['TLSv1', 'TLSv1.2']);
    expect(cache.get(target.ip, target.port)).toBe(1);
  });

  it('never sends an IP literal as SNI, and rung 3 never sends SNI at all', async () => {
    const ip = fakeTls(['hang', 'hang', 'ok']);
    const p1 = connectWithLadder(target, { tlsConnect: ip.connect, cache: new LadderCache() });
    await vi.advanceTimersByTimeAsync(6100);
    await p1;
    expect(ip.calls.every((c) => c.servername === undefined)).toBe(true);

    const v6 = fakeTls(['ok']);
    await connectWithLadder({ ip: 'fd00::1', port: 443, hostname: '[fd00::1]' }, { tlsConnect: v6.connect, cache: new LadderCache() });
    expect(v6.calls[0]!.servername).toBeUndefined();

    const dns = fakeTls(['hang', 'hang', 'ok']);
    const p2 = connectWithLadder({ ...target, hostname: 'router.home' }, { tlsConnect: dns.connect, cache: new LadderCache() });
    await vi.advanceTimersByTimeAsync(6100);
    await p2;
    expect(dns.calls.map((c) => c.servername)).toEqual(['router.home', 'router.home', undefined]);
  });

  it('rung 3 is reachable for IP literals (compact ClientHello)', async () => {
    const { connect, calls } = fakeTls(['hang', 'hang', 'ok']);
    const p = connectWithLadder(target, { tlsConnect: connect, cache: new LadderCache() });
    await vi.advanceTimersByTimeAsync(6100);
    expect((await p).info.rung).toBe(3);
    expect(calls[2]!.ciphers).toBeDefined();
  });

  it('honours the tuneOptions test seam without changing rung definitions', async () => {
    const { connect, calls } = fakeTls(['ok']);
    await connectWithLadder(target, {
      tlsConnect: connect,
      cache: new LadderCache(),
      tuneOptions: (_r, o) => ({ ...o, ciphers: 'ALL:@SECLEVEL=0' }),
    });
    expect(calls[0]!.ciphers).toBe('ALL:@SECLEVEL=0');
    expect(RUNGS[1].options.ciphers).toBeUndefined();
  });
});

describe('isProtocolVersionAlert', () => {
  it('recognises OpenSSL and BoringSSL phrasings', () => {
    expect(isProtocolVersionAlert(Object.assign(new Error('x'), { code: 'ERR_SSL_TLSV1_ALERT_PROTOCOL_VERSION' }))).toBe(true);
    expect(isProtocolVersionAlert(new Error('error:0A00042E:SSL routines::tlsv1 alert protocol version'))).toBe(true);
    expect(isProtocolVersionAlert(new Error('read ECONNRESET'))).toBe(false);
    expect(isProtocolVersionAlert(undefined)).toBe(false);
  });
});
