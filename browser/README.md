# Router Page browser (M0 + M1)

Electron 45.5.0 + TypeScript. Design: [`../docs/browser-plan.md`](../docs/browser-plan.md).

```
npm install
npm run build        # typecheck + bundle to dist/
npm start            # build + run the app
npm test             # unit + security regression + CI guard (Vitest)
npm run test:e2e     # Playwright _electron against the mock router
npm run test:hg531   # OPT-IN real-device smoke test (read-only), see below
npm run mock-router  # standalone mock legacy router on the system Node
```

## Layout

| Path | What |
|---|---|
| `src/main/proxy/` | in-process proxy: auth, scope, CONNECT peek + TLS MITM, forward proxy, public tunnel |
| `src/main/tls-ladder.ts` | upstream TLS rungs 1-4, per-(ip,port) cache |
| `src/main/ca.ts` | ephemeral in-memory CA + leaf minting |
| `src/main/scope-policy.ts` | resolve-once scope classification |
| `src/main/net-policy.ts` | request / navigation decisions (pure) |
| `src/main/security.ts` | sessions, proxy config, login, cert verify proc, webRequest, navigation policy |
| `src/main/shell.ts` | window + minimal toolbar + diagnostics readout |
| `test/mock-router/` | legacy-router fixtures (system Node/OpenSSL, TLS 1.0 needs `@SECLEVEL=0`) |
| `test/unit`, `test/e2e`, `test/hg531` | tests |

## Environment variables

| Variable | Effect |
|---|---|
| `ROUTERPAGE_TEST_MODE=1` | loopback counts as private scope (mock router). **Never set in production.** |
| `ROUTERPAGE_TEST_HOOKS=1` | exposes `globalThis.__rp` for Playwright (implied by test mode); relaxes nothing |
| `ROUTERPAGE_TEST_AUTH=user:pass` | answers HTTP 401 prompts (test mode only) |
| `ROUTERPAGE_USER_DATA=dir` | overrides the userData directory |
| `ROUTERPAGE_PORTABLE=1` | applies the portable userData rule when unpackaged |
| `ROUTERPAGE_LOG=file` | append-only debug log (Electron GUI processes don't print to a piped stdout) |
| `HG531_HOST` | real-device smoke test target (default `192.168.1.250`) |
| `ROUTERPAGE_E2E_NO_SANDBOX=1` | force `--no-sandbox` in the e2e harness (auto-detected otherwise) |

## Notes

* The e2e harness probes whether Chromium's renderer sandbox can start. In restricted environments
  (e.g. agent shells in a job object) it cannot and every navigation fails with `ERR_FAILED`; the harness
  then runs the **tests** with `--no-sandbox`. The shipped app never passes it.
* Do not call `app.enableSandbox()` in the app: with `--no-sandbox` it segfaults the main process.
  Every view already sets `sandbox: true`.
* `test:hg531` only loads the login page and issues the challenge `GET`; it never logs in or submits forms.
