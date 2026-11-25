import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: 'test/e2e',
  timeout: 90_000,
  testMatch: '**/*.e2e.ts',
  workers: 1,
  reporter: [['list']],
});
