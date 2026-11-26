// The quick chips under the start page's address field: what the user really opened, plus the one address
// most routers ship with. No other guesses: "Find my router" looks for the rest.

export const DEFAULT_ROUTER_IP = '192.168.1.1';

export interface Chip { ip: string; recent: boolean }

export function quickChips(recentIps: readonly string[]): Chip[] {
  const recent = [...new Set(recentIps)];
  const chips: Chip[] = recent.map((ip) => ({ ip, recent: true }));
  if (!recent.includes(DEFAULT_ROUTER_IP)) chips.push({ ip: DEFAULT_ROUTER_IP, recent: false });
  return chips;
}
