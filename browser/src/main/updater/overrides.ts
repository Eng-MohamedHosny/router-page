/**
 * Build-time updater config + test override gating (docs/auto-update-design.md §1, §6).
 *
 * Test overrides (feed URL, test public key, loopback http://127.0.0.1:<port>) are honoured
 * ONLY when `!isPackaged && testMode`.
 * Pure: no Electron imports.
 */
import type crypto from 'node:crypto';
import { isValidUpdateRepo, parseLoopbackFeedUrl } from './url-policy';
import { parseKeyMap } from './verify';

export interface ResolveUpdaterConfigInput {
  readonly isPackaged: boolean;
  readonly testMode: boolean;
  readonly bakedRepo: string;
  readonly bakedKeys: Record<string, string>;
  readonly env?: Record<string, string | undefined>;
}

export type ResolvedUpdaterConfig =
  | {
      readonly enabled: false;
      readonly reason: 'no-repo' | 'no-keys' | 'unconfigured';
    }
  | {
      readonly enabled: true;
      readonly repo: string;
      readonly keys: ReadonlyMap<string, crypto.KeyObject>;
      /** Only set when `!isPackaged && testMode` and `ROUTERPAGE_UPDATE_TEST_FEED_URL` is valid loopback http. */
      readonly feedBaseUrl?: string;
      /** Exact `http://127.0.0.1:<port>` origin allowed only when `feedBaseUrl` is active. */
      readonly loopbackOrigin?: string;
    };

export const ENV_TEST_FEED_URL = 'ROUTERPAGE_UPDATE_TEST_FEED_URL';
export const ENV_TEST_KEYS = 'ROUTERPAGE_UPDATE_TEST_KEYS';
export const ENV_TEST_REPO = 'ROUTERPAGE_UPDATE_TEST_REPO';

const DEFAULT_TEST_REPO = 'test/router-page-releases';

export function resolveUpdaterConfig(input: ResolveUpdaterConfigInput): ResolvedUpdaterConfig {
  const allowOverrides = !input.isPackaged && input.testMode;
  const env = input.env ?? {};

  let repo = input.bakedRepo.trim();
  let rawKeys: unknown = input.bakedKeys;
  let feedBaseUrl: string | undefined;
  let loopbackOrigin: string | undefined;

  if (allowOverrides) {
    const testFeed = parseLoopbackFeedUrl(env[ENV_TEST_FEED_URL]);
    if (testFeed) {
      feedBaseUrl = `${testFeed.origin}${testFeed.basePath}`;
      loopbackOrigin = testFeed.origin;
      if (!repo) repo = DEFAULT_TEST_REPO;
    }
    const testRepo = env[ENV_TEST_REPO]?.trim();
    if (testRepo && isValidUpdateRepo(testRepo)) {
      repo = testRepo;
    }
    const testKeysRaw = env[ENV_TEST_KEYS];
    if (testKeysRaw) {
      try {
        rawKeys = JSON.parse(testKeysRaw);
      } catch {
        rawKeys = {};
      }
    }
  }

  const hasValidRepo = isValidUpdateRepo(repo);
  let keys: Map<string, crypto.KeyObject>;
  try {
    keys = parseKeyMap(rawKeys);
  } catch {
    keys = new Map();
  }
  const hasKeys = keys.size > 0;

  if (!hasValidRepo && !hasKeys) {
    return { enabled: false, reason: 'unconfigured' };
  }
  if (!hasValidRepo) {
    return { enabled: false, reason: 'no-repo' };
  }
  if (!hasKeys) {
    return { enabled: false, reason: 'no-keys' };
  }

  return {
    enabled: true,
    repo,
    keys,
    ...(feedBaseUrl ? { feedBaseUrl, loopbackOrigin } : {}),
  };
}
