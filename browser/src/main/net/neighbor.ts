/**
 * The MAC address behind a LAN IPv4 address, from the OS ARP table (`arp -a <ip>`; works on
 * Windows 7 too). It is the identity of a plain-http router (signin/policy.ts). The headings are
 * localized, so only the entry line "<ip>  aa-bb-cc-dd-ee-ff  <type>" is read. Ask right after
 * talking to the address, while its entry is fresh.
 */
import { execFile } from 'node:child_process';
import net from 'node:net';
import path from 'node:path';

/**
 * The one unicast MAC listed for `ip`, as aa:bb:cc:dd:ee:ff. Undefined when there is none (not on
 * this link) or when interfaces disagree.
 */
export function parseArp(text: string, ip: string): string | undefined {
  const found = new Set<string>();
  for (const line of text.split(/\r?\n/)) {
    const [address, mac] = line.trim().split(/\s+/);
    if (address !== ip || !mac || !/^(?:[0-9a-f]{2}[-:]){5}[0-9a-f]{2}$/i.test(mac)) continue;
    const m = mac.toLowerCase().replace(/-/g, ':');
    // an odd first byte is multicast / broadcast; all zero is no answer
    if (parseInt(m.slice(0, 2), 16) % 2 === 0 && m !== '00:00:00:00:00:00') found.add(m);
  }
  return found.size === 1 ? [...found][0] : undefined;
}

const systemArp = (ip: string): Promise<string> =>
  new Promise((resolve) => {
    const exe = path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'arp.exe');
    execFile(exe, ['-a', ip], { timeout: 3000, windowsHide: true, encoding: 'utf8' }, (err, stdout) => resolve(err ? '' : stdout));
  });

export async function readMac(ip: string, run: (ip: string) => Promise<string> = systemArp): Promise<string | undefined> {
  if (!net.isIPv4(ip)) return undefined; // it becomes a command-line argument
  return parseArp(await run(ip).catch(() => ''), ip);
}
