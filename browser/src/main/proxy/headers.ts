/**
 * Header handling for the plain-HTTP forward path (plan section 11 #2 a/c) and the
 * public sub-resource policy (#1). Raw header arrays ([name, value, name, value, ...])
 * are used throughout so duplicates, casing and order survive.
 */

const HOP_BY_HOP = new Set([
  'connection',
  'keep-alive',
  'proxy-authenticate',
  'proxy-authorization',
  'proxy-connection',
  'te',
  'trailer',
  'transfer-encoding',
  'upgrade',
]);

/** Names listed in the Connection header are hop-by-hop too (RFC 9110 7.6.1). */
function connectionTokens(raw: string[]): Set<string> {
  const out = new Set<string>();
  for (let i = 0; i < raw.length; i += 2) {
    if (raw[i]!.toLowerCase() === 'connection') {
      for (const t of raw[i + 1]!.split(',')) {
        const n = t.trim().toLowerCase();
        if (n) out.add(n);
      }
    }
  }
  return out;
}

function filterHopByHop(raw: string[]): string[] {
  const listed = connectionTokens(raw);
  const out: string[] = [];
  for (let i = 0; i < raw.length; i += 2) {
    const lower = raw[i]!.toLowerCase();
    if (HOP_BY_HOP.has(lower) || listed.has(lower)) continue;
    out.push(raw[i]!, raw[i + 1]!);
  }
  return out;
}

/**
 * Request headers for the LAN: drops Proxy-Authorization (the per-launch secret must never
 * reach the LAN), Proxy-Connection and every hop-by-hop header. Content-Length is kept;
 * Transfer-Encoding is dropped and Node re-frames the body itself.
 */
export function filterRequestHeaders(raw: string[]): string[] {
  return filterHopByHop(raw);
}

/** Response headers back to Chromium: hop-by-hop dropped, multi-value headers preserved in order. */
export function filterResponseHeaders(raw: string[]): string[] {
  return filterHopByHop(raw);
}

/** False for the responses that never carry a body (HEAD, 1xx, 204, 304). */
export function responseHasBody(method: string | undefined, status: number): boolean {
  return method !== 'HEAD' && status >= 200 && status !== 204 && status !== 304;
}

/**
 * Drops Content-Length so Node re-frames the body (chunked). Embedded router web servers often declare
 * a length that does not match what they send; forwarding it makes Chromium reject the whole page.
 */
export function dropContentLength(raw: string[]): string[] {
  const out: string[] = [];
  for (let i = 0; i < raw.length; i += 2) {
    if (raw[i]!.toLowerCase() !== 'content-length') out.push(raw[i]!, raw[i + 1]!);
  }
  return out;
}

/** Strips Referer/Origin for requests that leave the LAN scope (plan section 11 #1). */
export function stripReferrerHeaders(headers: Record<string, string | string[]>): Record<string, string | string[]> {
  const out: Record<string, string | string[]> = {};
  for (const [k, v] of Object.entries(headers)) {
    const l = k.toLowerCase();
    if (l === 'referer' || l === 'origin') continue;
    out[k] = v;
  }
  return out;
}
