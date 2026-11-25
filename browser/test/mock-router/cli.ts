// Standalone mock router: `npm run mock-router` (system Node, TS type stripping).
import { startMockRouter } from './index.ts';

const mock = await startMockRouter({ host: process.env.MOCK_HOST ?? '127.0.0.1' });
console.log(JSON.stringify({ host: mock.host, httpPort: mock.httpPort, httpsPort: mock.httpsPort, tlsPort: mock.tlsPort }));
console.log(`http://${mock.host}:${mock.httpPort}/  (307 -> https front :${mock.httpsPort})`);
process.on('SIGINT', () => void mock.close().then(() => process.exit(0)));
