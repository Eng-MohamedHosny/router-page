/**
 * "Copy report" of the diagnostics popover: safe to paste into a public bug report. Same rules as the
 * self-test log: no cookies, passwords, user names, paths, query strings or Wi-Fi names; private
 * IPv4 addresses are masked to their /24.
 */
import type { DiagnosticsInfo } from '../../shared/contract';

const IPV4 = /\b(\d{1,3}\.\d{1,3}\.\d{1,3})\.\d{1,3}\b/g;

export const maskAddresses = (s: string): string => s.replace(IPV4, '$1.x');

/** Origin only: a router URL's path or query may carry session tokens. */
function safeAddress(address: string | null): string {
  if (!address) return '-';
  try {
    return maskAddresses(new URL(address).origin);
  } catch {
    return '-';
  }
}

export function buildReport(
  d: DiagnosticsInfo,
  extra: { electron: string; chromium: string; os: string; updater?: string; attempts?: string[]; error?: string; note?: string },
): string {
  const c = d.connection;
  // users read "Legacy" as an old version, so they see the bitness; support still gets the channel id
  const channelLabel = `${d.app.channel === 'modern' ? '64-bit' : '32-bit'} (${d.app.channel} channel)`;
  const lines = [
    'Router Page diagnostics',
    `app: ${d.app.version} · ${channelLabel} · ${d.app.installKind}, low-resource ${d.app.lowResource ? 'on' : 'off'}, hardware acceleration ${d.app.hardwareAcceleration ? 'on' : 'off'}`,
    `runtime: Electron ${extra.electron}, Chromium ${extra.chromium}, ${extra.os}`,
    extra.updater ? `updater: ${extra.updater}` : '',
    `address: ${safeAddress(d.address)}`,
    c
      ? `connection: ${c.mode}, ${c.tlsVersion ?? '-'}, ${c.cipher ?? '-'}, rung ${c.rung ?? '-'}, handshake ${c.handshakeMs ?? '-'} ms`
      : 'connection: -',
    c ? `certificate: ${c.certProblems.join(', ') || 'no problems'}${c.certSubject ? ` (${c.certSubject})` : ''}, valid to ${c.certValidTo ?? '-'}` : '',
    `network: subnet ${d.network.subnet ?? '-'}, gateway ${d.network.gateway ?? '-'}, ${d.network.wifiName ? 'Wi-Fi' : 'wired or unknown'}`,
    ...(extra.attempts ?? []).map((a) => `attempt: ${a}`),
    extra.error ? `error: ${extra.error}` : '',
    extra.note ? `note: ${extra.note}` : '',
  ];
  return maskAddresses(lines.filter(Boolean).join('\n')) + '\n';
}
