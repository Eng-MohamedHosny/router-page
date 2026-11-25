/**
 * Which network the PC is on: address, subnet and gateway (os + the IPv4 route table) and the Wi-Fi
 * name (netsh). Both tools print LOCALIZED text (e.g. Arabic Windows), so only locale-independent
 * facts are parsed: dotted quads, MAC addresses and the literal "SSID". Anything unclear is null.
 */
import { execFile } from 'node:child_process';
import os from 'node:os';
import path from 'node:path';
import type { NetworkInfo } from '../../shared/contract';
import { classifyAddress } from '../scope-policy';

export interface DefaultRoute {
  gateway: string;
  interfaceIp: string;
  metric: number;
}

const IPV4 = String.raw`(\d{1,3}(?:\.\d{1,3}){3})`;
const ROUTE_LINE = new RegExp(String.raw`^\s*0\.0\.0\.0\s+0\.0\.0\.0\s+${IPV4}\s+${IPV4}\s+(\d+)\s*$`);

/** `route print -4 0.0.0.0`: only the numeric "0.0.0.0 0.0.0.0 gateway interface metric" rows. */
export function parseDefaultRoutes(text: string): DefaultRoute[] {
  const out: DefaultRoute[] = [];
  for (const line of text.split(/\r?\n/)) {
    const m = ROUTE_LINE.exec(line);
    if (m) out.push({ gateway: m[1]!, interfaceIp: m[2]!, metric: Number(m[3]) });
  }
  return out.sort((a, b) => a.metric - b.metric);
}

const toInt = (ip: string) => ip.split('.').reduce((n, p) => ((n << 8) | Number(p)) >>> 0, 0);
const toIp = (n: number) => [24, 16, 8, 0].map((s) => (n >>> s) & 255).join('.');

/** ('192.168.1.50', '255.255.255.0') -> '192.168.1.0/24' */
export function subnetOf(ip: string, netmask: string): string {
  const mask = toInt(netmask);
  let bits = 0;
  for (let m = mask; m & 0x80000000; m = (m << 1) >>> 0) bits++;
  return `${toIp((toInt(ip) & mask) >>> 0)}/${bits}`;
}

const MAC = /(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}/gi;
const normalizeMac = (m: string) => m.toLowerCase().replace(/-/g, ':');

/**
 * `netsh wlan show interfaces`: the SSID of the interface whose MAC address is `mac` (the adapter
 * carrying the default route). Null when that adapter is not a connected Wi-Fi adapter, or when the
 * name did not survive the console code page.
 */
export function parseWifiName(text: string, mac: string | undefined): string | null {
  if (!mac) return null;
  const want = normalizeMac(mac);
  // one blank-line separated block per wireless interface
  for (const block of text.split(/\r?\n\s*\r?\n/)) {
    if (!(block.match(MAC) ?? []).some((m) => normalizeMac(m) === want)) continue;
    const ssid = /^\s*SSID\s*:\s?(.+?)\s*$/m.exec(block)?.[1];
    if (!ssid || ssid.includes('�') || /[\u0000-\u001f]/.test(ssid) || ssid.length > 64) return null;
    return ssid;
  }
  return null;
}

export interface NetworkDeps {
  interfaces?: () => ReturnType<typeof os.networkInterfaces>;
  run?: (command: 'route' | 'netsh', args: string[]) => Promise<string>;
}

const systemRun = (command: 'route' | 'netsh', args: string[]): Promise<string> =>
  new Promise((resolve) => {
    const exe = path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', `${command}.exe`);
    execFile(exe, args, { timeout: 3000, windowsHide: true, encoding: 'utf8' }, (err, stdout) => resolve(err ? '' : stdout));
  });

const EMPTY: NetworkInfo = { wifiName: null, pcIp: null, subnet: null, gateway: null };

export async function readNetworkInfo(deps: NetworkDeps = {}): Promise<NetworkInfo> {
  const run = deps.run ?? systemRun;
  const interfaces = (deps.interfaces ?? os.networkInterfaces)();
  const addresses = Object.values(interfaces)
    .flat()
    // `family` is 'IPv4' on Node 16 and 24, but was the number 4 in some 18.x releases
    .filter((a): a is os.NetworkInterfaceInfo => !!a && !a.internal && (a.family === 'IPv4' || (a.family as unknown) === 4))
    .filter((a) => classifyAddress(a.address)?.cls === 'private');
  if (!addresses.length) return { ...EMPTY };

  const routes = parseDefaultRoutes(await run('route', ['print', '-4', '0.0.0.0']));
  const route = routes.find((r) => addresses.some((a) => a.address === r.interfaceIp));
  const own = (route && addresses.find((a) => a.address === route.interfaceIp)) || addresses[0]!;
  const wifiName = parseWifiName(await run('netsh', ['wlan', 'show', 'interfaces']), own.mac);
  return {
    wifiName,
    pcIp: own.address,
    subnet: subnetOf(own.address, own.netmask),
    gateway: route?.gateway ?? null,
  };
}

/** A short-lived cache: several callers ask at once and each read spawns two processes. */
export function createNetworkReader(deps: NetworkDeps = {}, ttlMs = 5000): () => Promise<NetworkInfo> {
  let value: Promise<NetworkInfo> | undefined;
  let at = 0;
  return () => {
    if (!value || Date.now() - at > ttlMs) {
      at = Date.now();
      value = readNetworkInfo(deps).catch(() => ({ ...EMPTY }));
    }
    return value;
  };
}
