/**
 * Which release channel this bundle is (docs/platform-plan.md section 1).
 *
 *  - modern: Windows 10/11 x64, Electron 42 (pinned)
 *  - legacy: Windows 7/8/8.1 and every 32-bit Windows, ia32, Electron 22 (pinned, EOL Chromium 108)
 *
 * esbuild bakes the channel into the bundle (`define: __RP_CHANNEL__`). Un-bundled code (unit tests)
 * falls back to deriving it from the runtime's Electron major version.
 */
declare const __RP_CHANNEL__: string | undefined;

export type ChannelId = 'modern' | 'legacy';

/** Last Electron major that still ships ia32 / runs on Windows 7 is 22 (23+ dropped Win7/8/8.1). */
export const LEGACY_MAX_ELECTRON_MAJOR = 22;

export function electronMajor(versions: { electron?: string } = process.versions): number {
  const m = /^(\d+)\./.exec(versions.electron ?? '');
  return m ? Number(m[1]) : 0;
}

export function currentChannel(
  versions: { electron?: string } = process.versions,
  baked: string | undefined = typeof __RP_CHANNEL__ === 'undefined' ? undefined : __RP_CHANNEL__,
): ChannelId {
  if (baked === 'modern' || baked === 'legacy') return baked;
  const major = electronMajor(versions);
  return major > 0 && major <= LEGACY_MAX_ELECTRON_MAJOR ? 'legacy' : 'modern';
}

/** Everything that differs by channel and is not a plain Electron API difference (those live in compat.ts). */
export interface ChannelPolicy {
  id: ChannelId;
  /**
   * Chromium 108 is unpatched: on legacy EVERY public sub-resource is blocked unless the user opted
   * that host in (strict LAN-only). Modern keeps the narrower section-11 rules (public css/font/image only).
   */
  strictLanOnly: boolean;
  /** Modern ships without dxcompiler.dll/dxil.dll, so WebGPU must be switched off with them. */
  disableWebGpu: boolean;
}

export function channelPolicy(id: ChannelId): ChannelPolicy {
  return { id, strictLanOnly: id === 'legacy', disableWebGpu: id === 'modern' };
}

/** Does the running Electron match what this bundle was built for? (logged by the self-test) */
export function runtimeMatchesChannel(id: ChannelId, versions: { electron?: string } = process.versions): boolean {
  const major = electronMajor(versions);
  return id === 'legacy' ? major <= LEGACY_MAX_ELECTRON_MAJOR : major > LEGACY_MAX_ELECTRON_MAJOR;
}
