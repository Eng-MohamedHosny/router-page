import { defineConfig } from '@playwright/test';

// Opt-in real-device smoke test (needs the HG531 reachable on the LAN).
export default defineConfig({
  testDir: 'test/hg531',
  timeout: 120_000,
  testMatch: '**/*.hg531.ts',
  workers: 1,
  reporter: [['list']],
});
