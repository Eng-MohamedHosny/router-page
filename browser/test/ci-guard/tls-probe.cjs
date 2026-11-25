// Runs INSIDE Electron's Node (ELECTRON_RUN_AS_NODE=1), i.e. on Electron's BoringSSL.
// Usage: electron tls-probe.cjs <port> <legacy|tls13> [host]
// Prints one JSON line. Guards against an Electron/BoringSSL upgrade that drops TLS 1.0/1.1.
const tls = require('node:tls');

const [, , portArg, mode, hostArg] = process.argv;
const port = Number(portArg);
const host = hostArg || '127.0.0.1';
const out = (o) => {
  console.log(JSON.stringify(o));
  process.exit(0);
};

const opts =
  mode === 'tls13'
    ? { minVersion: 'TLSv1', maxVersion: 'TLSv1.3' } // what Chromium would offer: must hang on the blackhole
    : { minVersion: 'TLSv1', maxVersion: 'TLSv1.2' }; // ladder rung 1
const s = tls.connect({ host, port, rejectUnauthorized: false, ...opts }, () => {
  const protocol = s.getProtocol();
  const cipher = s.getCipher().name;
  s.write(`GET /ping HTTP/1.1\r\nHost: ${host}\r\nConnection: close\r\n\r\n`);
  let body = '';
  s.on('data', (d) => (body += d.toString('latin1')));
  s.on('close', () => out({ ok: true, protocol, cipher, versions: process.versions.electron, status: /^HTTP\/1\.\d (\d+)/.exec(body)?.[1], pong: body.includes('pong') }));
});
s.on('error', (e) => out({ ok: false, error: e.message, versions: process.versions.electron }));
setTimeout(() => out({ ok: false, hung: true, versions: process.versions.electron }), 4000);
