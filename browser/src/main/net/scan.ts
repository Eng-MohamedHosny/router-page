/**
 * Finds routers on the current subnet: the gateway plus the addresses routers usually have. Each
 * candidate gets a TCP probe; a responder gets one anonymous `GET /` (no cookies, no credentials)
 * through the same TLS ladder the proxy uses, to label it from its <title> / Server header.
 */
import net from 'node:net';
import type { FoundRouter, NetworkInfo } from '../../shared/contract';
import { classifyAddress } from '../scope-policy';
import { connectWithLadder, type LadderDeps } from '../tls-ladder';
import { tlsLabel } from './format';
import { reach, type Ports } from './reach';

export const COMMON_ADDRESSES = ['192.168.0.1', '192.168.1.1', '192.168.8.1', '192.168.100.1', '10.0.0.1'];

/** Gateway first, then .1 / .254 / .250 of the PC's subnet, then common router addresses. */
export function scanCandidates(network: Pick<NetworkInfo, 'gateway' | 'pcIp' | 'subnet'>): string[] {
  const out: string[] = [];
  const add = (ip: string | null | undefined) => {
    if (ip && ip !== network.pcIp && !out.includes(ip) && classifyAddress(ip)?.cls === 'private') out.push(ip);
  };
  add(network.gateway);
  const base = (network.pcIp ?? network.gateway)?.split('.').slice(0, 3).join('.');
  if (base) for (const last of [1, 254, 250]) add(`${base}.${last}`);
  for (const ip of COMMON_ADDRESSES) add(ip);
  return out;
}

export interface PageFacts {
  title?: string;
  server?: string;
  certSubject?: string;
}

const VENDORS: [RegExp, string][] = [
  [/huawei|mediarouter\.home/i, 'Huawei'],
  [/zyxel|web-based configurator/i, 'Zyxel'],
  [/tp-?link/i, 'TP-Link'],
  [/d-?link/i, 'D-Link'],
  [/netgear/i, 'NETGEAR'],
  [/\bzte\b|zxhn/i, 'ZTE'],
  [/\basus/i, 'ASUS'],
  [/mikrotik|routeros/i, 'MikroTik'],
  [/linksys/i, 'Linksys'],
  [/tenda/i, 'Tenda'],
  [/technicolor|thomson/i, 'Technicolor'],
  [/sagemcom/i, 'Sagemcom'],
  [/draytek|vigor/i, 'DrayTek'],
  [/ubiquiti|unifi/i, 'Ubiquiti'],
];

const GENERIC_TITLE = /^(|login|log ?in|sign ?in|index|home|welcome|document|untitled|main|router|web ?ui|\d{3}\b.*|object moved|redirect.*|welcome to the web-based configurator)$/i;

const clean = (s: string | undefined) =>
  (s ?? '')
    .replace(/[\u0000-\u001f\u007f-\u009f]/g, ' ')
    .replace(/\s+/g, ' ')
    // decorations around a title, as in ".::Welcome to the Web-Based Configurator::."
    .replace(/^[\s.:|*~=_-]+|[\s.:|*~=_-]+$/g, '')
    .slice(0, 60);

/** Best-effort human label, e.g. "Huawei HG531"; null when the page says nothing useful. */
export function labelFrom(facts: PageFacts): string | null {
  const title = clean(facts.title);
  const server = clean(facts.server);
  const haystack = `${title} ${server} ${facts.certSubject ?? ''}`;
  const vendor = VENDORS.find(([re]) => re.test(haystack))?.[1];
  const model = /\b(HG\d{3}[a-z]?)\b/i.exec(haystack)?.[1];
  if (model) return `Huawei ${model.slice(0, 5).toUpperCase()}${model.slice(5).toLowerCase()}`;
  if (!GENERIC_TITLE.test(title)) return title;
  if (vendor) return `${vendor} router`;
  return server || null;
}

/** <title> and Server header from the start of a raw HTTP response. */
export function parseHttpResponse(raw: string): { title?: string; server?: string } {
  const split = raw.indexOf('\r\n\r\n');
  const head = split < 0 ? raw : raw.slice(0, split);
  const body = split < 0 ? '' : raw.slice(split + 4);
  const server = /^server:[ \t]*(.*)$/im.exec(head)?.[1]?.trim();
  const title = /<title[^>]*>([\s\S]{0,300}?)<\/title>/i.exec(body)?.[1];
  const decode = (s: string) =>
    s
      .replace(/&amp;/g, '&')
      .replace(/&lt;/g, '<')
      .replace(/&gt;/g, '>')
      .replace(/&quot;/g, '"')
      .replace(/&#39;/g, "'")
      .replace(/&nbsp;/g, ' ');
  return { ...(title !== undefined ? { title: decode(title) } : {}), ...(server ? { server } : {}) };
}

/** Sends one GET / on an already connected socket and reads at most 64 KiB. */
function getRoot(socket: net.Socket, host: string, timeoutMs: number): Promise<string> {
  return new Promise((resolve) => {
    const chunks: Buffer[] = [];
    let size = 0;
    let done = false;
    const finish = () => {
      if (done) return;
      done = true;
      clearTimeout(timer);
      socket.destroy();
      resolve(Buffer.concat(chunks).toString('utf8'));
    };
    const timer = setTimeout(finish, timeoutMs);
    socket.on('data', (c: Buffer) => {
      chunks.push(c);
      size += c.length;
      if (size > 65536 || /<\/title>/i.test(c.toString('latin1'))) finish();
    });
    socket.once('end', finish);
    socket.once('close', finish);
    socket.on('error', finish);
    socket.write(`GET / HTTP/1.1\r\nHost: ${host}\r\nUser-Agent: RouterPage\r\nAccept: text/html\r\nConnection: close\r\n\r\n`);
  });
}

export interface IdentifyDeps {
  ladder?: LadderDeps;
  timeoutMs?: number;
}

/** What answers at `ip`: the label and the TLS version we negotiated (or "HTTP"). */
export async function identify(
  ip: string,
  open: { https?: number; http?: number },
  deps: IdentifyDeps = {},
): Promise<{ label: string | null; tls: string | null }> {
  const timeoutMs = deps.timeoutMs ?? 3000;
  let tls: string | null = null;
  let facts: PageFacts = {};
  if (open.https !== undefined) {
    try {
      const r = await connectWithLadder({ ip, port: open.https, hostname: ip }, deps.ladder);
      tls = tlsLabel(r.info.protocol);
      facts.certSubject = r.info.peer?.subject;
      Object.assign(facts, parseHttpResponse(await getRoot(r.socket, ip, timeoutMs)));
    } catch {
      /* TLS failed (or is turned off): the plain page may still label it */
    }
  }
  if (open.http !== undefined && (!tls || (!facts.title && !facts.server))) {
    const socket = net.connect({ host: ip, port: open.http });
    const connected = await new Promise<boolean>((resolve) => {
      const t = setTimeout(() => resolve(false), timeoutMs);
      socket.once('connect', () => (clearTimeout(t), resolve(true)));
      socket.once('error', () => (clearTimeout(t), resolve(false)));
    });
    if (connected) {
      const plain = parseHttpResponse(await getRoot(socket, ip, timeoutMs));
      facts = { ...plain, ...facts, ...(facts.title ? {} : plain.title ? { title: plain.title } : {}) };
      if (!tls && open.https === undefined) tls = 'HTTP';
    } else socket.destroy();
  }
  return { label: labelFrom(facts), tls };
}

export interface ScanDeps {
  candidates: readonly string[];
  portsFor: (ip: string) => Ports;
  savedIdFor: (ip: string) => string | null;
  ladder?: LadderDeps;
  concurrency?: number;
  connectTimeoutMs?: number;
  identify?: typeof identify;
  reach?: typeof reach;
}

export async function scanNetwork(deps: ScanDeps): Promise<FoundRouter[]> {
  const found = new Map<string, FoundRouter>();
  const queue = [...deps.candidates];
  const probe = deps.reach ?? reach;
  const label = deps.identify ?? identify;
  const worker = async () => {
    for (let ip = queue.shift(); ip; ip = queue.shift()) {
      const ports = deps.portsFor(ip);
      const r = await probe(ip, [ports.https, ports.http], { timeoutMs: deps.connectTimeoutMs ?? 1200, graceMs: 400 });
      if (!r.open.length) continue;
      const open = {
        ...(r.open.includes(ports.https) ? { https: ports.https } : {}),
        ...(r.open.includes(ports.http) ? { http: ports.http } : {}),
      };
      const who = await label(ip, open, { ladder: deps.ladder }).catch(() => ({ label: null, tls: null }));
      found.set(ip, { ip, label: who.label, tls: who.tls, savedId: deps.savedIdFor(ip) });
    }
  };
  await Promise.all(Array.from({ length: Math.min(deps.concurrency ?? 6, queue.length) }, worker));
  return deps.candidates.flatMap((ip) => found.get(ip) ?? []); // candidate order: gateway first
}
