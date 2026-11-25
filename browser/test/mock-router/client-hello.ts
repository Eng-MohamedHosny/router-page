/**
 * Minimal TLS ClientHello inspection for the TLS 1.3 "blackhole" front: a legacy router that
 * hangs silently when the ClientHello offers TLS 1.3 (supported_versions contains 0x0304).
 */

export type ClientHelloVerdict = 'offers-tls13' | 'no-tls13' | 'incomplete' | 'not-tls';

export function inspectClientHello(buf: Buffer): ClientHelloVerdict {
  if (buf.length < 1) return 'incomplete';
  if (buf[0] !== 0x16) return 'not-tls';
  if (buf.length < 5) return 'incomplete';
  const recordLen = buf.readUInt16BE(3);
  if (buf.length < 5 + recordLen) return 'incomplete';

  let p = 5;
  if (buf[p] !== 0x01) return 'not-tls'; // not a ClientHello
  p += 4; // handshake type + 3-byte length
  p += 2 + 32; // legacy_version + random
  if (p + 1 > buf.length) return 'not-tls';
  p += 1 + buf[p]!; // session id
  if (p + 2 > buf.length) return 'not-tls';
  p += 2 + buf.readUInt16BE(p); // cipher suites
  if (p + 1 > buf.length) return 'not-tls';
  p += 1 + buf[p]!; // compression methods
  if (p + 2 > buf.length) return 'no-tls13'; // no extensions at all (very old client)
  const extEnd = Math.min(p + 2 + buf.readUInt16BE(p), buf.length);
  p += 2;
  while (p + 4 <= extEnd) {
    const type = buf.readUInt16BE(p);
    const len = buf.readUInt16BE(p + 2);
    p += 4;
    if (type === 0x002b) {
      // supported_versions (ClientHello form): 1-byte list length + 2-byte versions
      const listLen = buf[p]!;
      for (let i = 0; i + 1 < listLen && p + 1 + i + 1 < buf.length; i += 2) {
        if (buf.readUInt16BE(p + 1 + i) === 0x0304) return 'offers-tls13';
      }
      return 'no-tls13';
    }
    p += len;
  }
  return 'no-tls13';
}
