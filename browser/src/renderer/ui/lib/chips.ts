// The quick chips under the start page's address field: what the user really opened, plus the one address
// most routers ship with. No other guesses: "Find my router" looks for the rest.

export const DEFAULT_ROUTER_IP = '192.168.1.1';

export interface Chip { ip: string; recent: boolean }

/** The address without its port: recent entries are "host" or "host:port". */
const hostOf = (address: string): string => address.replace(/:\d+$/, '');

/** The first (newest) entry of every IP: the same router is never listed twice. */
export function oncePerIp(addresses: readonly string[]): string[] {
  const seen = new Set<string>();
  return addresses.filter((a) => !seen.has(hostOf(a)) && !!seen.add(hostOf(a)));
}

export function quickChips(recentIps: readonly string[]): Chip[] {
  const recent = oncePerIp(recentIps);
  const chips: Chip[] = recent.map((ip) => ({ ip, recent: true }));
  if (!recent.some((a) => hostOf(a) === DEFAULT_ROUTER_IP)) chips.push({ ip: DEFAULT_ROUTER_IP, recent: false });
  return chips;
}
