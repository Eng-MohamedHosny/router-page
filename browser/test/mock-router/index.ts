/**
 * Mock legacy router (plan section 7). Runs on the SYSTEM Node/OpenSSL (not Electron).
 *
 *   httpPort   plain HTTP; `/` answers 307 -> https://host:httpsPort/ (like the HG531)
 *   httpsPort  TLS "front": peeks the ClientHello and goes silent when it offers TLS 1.3, otherwise
 *              forwards to the TLS 1.0-only server (AES256-SHA, expired self-signed cert)
 *   tlsPort    the TLS 1.0-only server directly (no blackhole), used by the CI guard
 *
 * TLS 1.0 on a modern OpenSSL 3 needs `@SECLEVEL=0`, which is what we pass below. Node 26's
 * bundled OpenSSL serves TLS 1.0 + AES256-SHA fine with that setting.
 */
import http from 'node:http';
import https from 'node:https';
import net from 'node:net';
import type { AddressInfo } from 'node:net';
import { WebSocketServer } from 'ws';
import { makeExpiredSelfSignedCert } from './certs.ts';
import { inspectClientHello } from './client-hello.ts';
import { handleRequest, type AppContext } from './app.ts';

export interface MockRouter {
  host: string;
  httpPort: number;
  httpsPort: number;
  tlsPort: number;
  /** Count of connections the front blackholed because they offered TLS 1.3. */
  blackholed(): number;
  /** HTTP requests the mock actually served (plain + TLS). */
  served(): number;
  /** form-login submissions and requests that carried an Authorization header to `/` */
  stats: NonNullable<AppContext['stats']>;
  close(): Promise<void>;
}

export interface MockOptions {
  host?: string;
  /** listen on these ports (restarting a mock at the same address, e.g. with a new certificate) */
  ports?: { http: number; https: number };
  /** form-login password */
  password?: string;
  /** `/` demands HTTP Basic or Digest auth instead of showing the login form */
  rootAuth?: 'basic' | 'digest';
  /** serve the ZyXEL-like single-page app */
  zyxel?: AppContext['zyxel'];
  pages?: AppContext['pages'];
  /** hand-written login pages for the generic sign-in; change `.fixture` at any time */
  generic?: AppContext['generic'];
}

export async function startMockRouter(opts: MockOptions = {}): Promise<MockRouter> {
  const host = opts.host ?? '127.0.0.1';
  const stats: MockRouter['stats'] = { logins: 0, authHeaders: 0 };
  const cert = await makeExpiredSelfSignedCert();
  let httpsPort = 0;
  const sockets = new Set<net.Socket>();
  const track = (s: net.Socket) => {
    sockets.add(s);
    s.once('close', () => sockets.delete(s));
  };
  let blackholeCount = 0;
  let servedCount = 0;

  const shared = { password: opts.password, rootAuth: opts.rootAuth, stats, zyxel: opts.zyxel, pages: opts.pages, generic: opts.generic };
  const plainCtx: AppContext = { scheme: 'http', httpsOrigin: () => `https://${host}:${httpsPort}`, ...shared };
  const tlsCtx: AppContext = { scheme: 'https', httpsOrigin: () => `https://${host}:${httpsPort}`, ...shared };

  const httpServer = http.createServer((req, res) => {
    servedCount++;
    void handleRequest(plainCtx, req, res).catch(() => res.destroy());
  });
  const tlsServer = https.createServer(
    {
      key: cert.keyPem,
      cert: cert.certPem,
      minVersion: 'TLSv1',
      maxVersion: 'TLSv1',
      ciphers: 'AES256-SHA:@SECLEVEL=0',
      honorCipherOrder: true,
    },
    (req, res) => {
      servedCount++;
      void handleRequest(tlsCtx, req, res).catch(() => res.destroy());
    },
  );
  for (const s of [httpServer, tlsServer]) {
    s.on('connection', track);
    s.on('secureConnection', track);
    s.on('clientError', (_e, sock) => sock.destroy());
  }

  // WebSocket echo on both listeners (`/ws`).
  const wss = new WebSocketServer({ noServer: true });
  wss.on('connection', (ws) => {
    ws.on('message', (data, isBinary) => ws.send(isBinary ? data : `echo:${data.toString()}`));
  });
  for (const s of [httpServer, tlsServer]) {
    s.on('upgrade', (req, socket, head) => {
      if (new URL(req.url ?? '/', 'http://x').pathname !== '/ws') return void socket.destroy();
      wss.handleUpgrade(req, socket, head, (ws) => wss.emit('connection', ws, req));
    });
  }

  const listen = (server: http.Server | https.Server | net.Server, port = 0): Promise<number> =>
    new Promise((resolve, reject) => {
      server.once('error', reject);
      server.listen(port, host, () => resolve((server.address() as AddressInfo).port));
    });

  const httpPort = await listen(httpServer, opts.ports?.http);
  const tlsPort = await listen(tlsServer);

  // TLS front with the TLS 1.3 blackhole.
  const front = net.createServer((client) => {
    track(client);
    client.on('error', () => {});
    const chunks: Buffer[] = [];
    const onData = (chunk: Buffer) => {
      chunks.push(chunk);
      const buf = Buffer.concat(chunks);
      const verdict = inspectClientHello(buf);
      if (verdict === 'incomplete') return;
      client.removeListener('data', onData);
      if (verdict === 'offers-tls13') {
        blackholeCount++;
        client.pause(); // stay silent forever: no alert, no close (the HG531 behaviour)
        return;
      }
      const upstream = net.connect(tlsPort, host, () => {
        upstream.write(buf);
        client.pipe(upstream);
        upstream.pipe(client);
      });
      track(upstream);
      upstream.on('error', () => client.destroy());
      client.on('close', () => upstream.destroy());
      upstream.on('close', () => client.destroy());
    };
    client.on('data', onData);
  });
  httpsPort = await listen(front, opts.ports?.https);

  return {
    host,
    httpPort,
    httpsPort,
    tlsPort,
    blackholed: () => blackholeCount,
    served: () => servedCount,
    stats,
    close: () =>
      new Promise<void>((resolve) => {
        for (const s of sockets) s.destroy();
        wss.close();
        let pending = 3;
        const done = () => --pending === 0 && resolve();
        httpServer.close(done);
        tlsServer.close(done);
        front.close(done);
      }),
  };
}
