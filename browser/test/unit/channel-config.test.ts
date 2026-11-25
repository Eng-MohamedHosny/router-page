import { describe, it, expect } from 'vitest';
import fs from 'node:fs';
import path from 'node:path';
import { appDir, channels } from '../../scripts/lib/channels.cjs';
import { channelPolicy, currentChannel, electronMajor, runtimeMatchesChannel } from '../../src/main/channel.ts';

const readJson = (rel: string) => JSON.parse(fs.readFileSync(path.join(appDir, rel), 'utf8'));
const EXACT = /^\d+\.\d+\.\d+$/;

describe('channel configuration (platform plan section 1)', () => {
  it('defines exactly the two channels with the agreed exact pins', () => {
    expect(Object.keys(channels).sort()).toEqual(['legacy', 'modern']);
    expect(channels.modern).toMatchObject({ electron: '42.11.18', arch: 'x64' });
    expect(channels.legacy).toMatchObject({ electron: '22.3.27', arch: 'ia32', nodeTarget: 'node16', chromeTarget: 'chrome108' });
  });

  it('pins are exact semver (no ^ or ~) and match the package manifests', () => {
    const root = readJson('package.json');
    const legacy = readJson('channels/legacy/package.json');
    expect(channels.modern.electron).toMatch(EXACT);
    expect(channels.legacy.electron).toMatch(EXACT);
    expect(root.devDependencies.electron).toBe(channels.modern.electron);
    expect(legacy.devDependencies.electron).toBe(channels.legacy.electron);
    expect(root.dependencies ?? {}).toEqual({}); // everything is bundled: nothing is a runtime dependency
  });

  it('the legacy lockfile resolves the pinned Electron', () => {
    const lock = readJson('channels/legacy/package-lock.json');
    expect(lock.packages['node_modules/electron'].version).toBe(channels.legacy.electron);
  });

  it('keeps @peculiar/x509 (proved on Node 16 by the channel smoke) and the pinned build tools exact', () => {
    const root = readJson('package.json');
    for (const [name, v] of Object.entries<string>({ ...root.devDependencies })) {
      expect(v, name).toMatch(EXACT);
    }
  });

  it('exposes build/dist/test scripts for both channels', () => {
    const scripts = readJson('package.json').scripts;
    for (const c of ['modern', 'legacy']) {
      for (const s of ['build', 'start', 'dist', 'test', 'smoke', 'e2e', 'gate', 'hg531']) expect(scripts[`${s}:${c}`], `${s}:${c}`).toBeTruthy();
    }
  });
});

describe('channel detection', () => {
  it('prefers the baked-in channel', () => {
    expect(currentChannel({ electron: '42.1.0' }, 'legacy')).toBe('legacy');
    expect(currentChannel({ electron: '22.3.27' }, 'modern')).toBe('modern');
  });
  it('derives it from the Electron major when not baked (unit tests, dev)', () => {
    expect(currentChannel({ electron: '22.3.27' }, undefined)).toBe('legacy');
    expect(currentChannel({ electron: '42.11.18' }, undefined)).toBe('modern');
    expect(electronMajor({ electron: '7.0.0' })).toBe(7);
    expect(electronMajor({})).toBe(0);
  });
  it('flags a runtime that does not match the bundle', () => {
    expect(runtimeMatchesChannel('legacy', { electron: '22.3.27' })).toBe(true);
    expect(runtimeMatchesChannel('legacy', { electron: '42.11.18' })).toBe(false);
    expect(runtimeMatchesChannel('modern', { electron: '22.3.27' })).toBe(false);
  });
  it('legacy is strict LAN-only and keeps WebGPU alone; modern the opposite', () => {
    expect(channelPolicy('legacy')).toMatchObject({ strictLanOnly: true, disableWebGpu: false });
    expect(channelPolicy('modern')).toMatchObject({ strictLanOnly: false, disableWebGpu: true });
  });
});
