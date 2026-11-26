import { defineConfig } from '@playwright/test';

// Screenshots of the real app into docs/ui-build/screens/app (not part of the test gate).
export default defineConfig({
  testDir: 'test/shots',
  timeout: 180_000,
  testMatch: '**/*.shots.ts',
  workers: 1,
  reporter: [['list']],
});
