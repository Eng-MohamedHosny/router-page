/** Runtime flags, read once from the environment. */
export interface RuntimeConfig {
  /** Loopback counts as private scope (mock router). Never set in production. */
  testMode: boolean;
  /** Expose globalThis.__rp for Playwright. Implied by test mode. */
  testHooks: boolean;
  /** user:pass answered to HTTP 401 `login` events, test mode only. */
  testAuth?: { username: string; password: string };
  /** Overrides the userData directory (test isolation). */
  userDataOverride?: string;
  /** Dev only: sign in with the generic form model alone. A packaged build ignores it. */
  forceGenericSignIn: boolean;
}

export function readConfig(env: NodeJS.ProcessEnv = process.env): RuntimeConfig {
  const testMode = env.ROUTERPAGE_TEST_MODE === '1';
  let testAuth: RuntimeConfig['testAuth'];
  if (testMode && env.ROUTERPAGE_TEST_AUTH) {
    const i = env.ROUTERPAGE_TEST_AUTH.indexOf(':');
    if (i > 0) {
      testAuth = { username: env.ROUTERPAGE_TEST_AUTH.slice(0, i), password: env.ROUTERPAGE_TEST_AUTH.slice(i + 1) };
    }
  }
  return {
    testMode,
    testHooks: testMode || env.ROUTERPAGE_TEST_HOOKS === '1',
    testAuth,
    userDataOverride: env.ROUTERPAGE_USER_DATA || undefined,
    forceGenericSignIn: env.ROUTERPAGE_SIGNIN_FORCE_GENERIC === '1',
  };
}
