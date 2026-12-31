import { defineConfig, devices } from '@playwright/test';

/**
 * End-to-end tests of the whole app in a real browser: Keycloak login, upload, background
 * processing, streamed answers, the PDF source viewer, isolation between users, and an
 * accessibility check (axe) of every screen.
 *
 * Needs the helper services running (`docker compose up -d` or `scripts/dev-up.ps1`).
 * Starts the backend (with a predictable chat model instead of Gemini, see E2eApplication)
 * and the Angular dev server itself, unless they're already running.
 *
 * PW_CHANNEL=msedge (or chrome) uses an installed browser instead of Playwright's Chromium.
 */
const windows = process.platform === 'win32';

export default defineConfig({
  testDir: './tests',
  timeout: 90_000,
  expect: { timeout: 15_000 },
  fullyParallel: true,
  forbidOnly: !!process.env['CI'],
  retries: process.env['CI'] ? 1 : 0,
  workers: process.env['CI'] ? 2 : 3,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: 'http://localhost:4201',
    channel: process.env['PW_CHANNEL'] || undefined,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'], viewport: { width: 1440, height: 900 } }, testIgnore: /phone/ },
    { name: 'phone', use: { ...devices['Pixel 7'] }, testMatch: /phone/ },
  ],
  webServer: [
    {
      command: `${windows ? 'mvnw.cmd' : 'sh ./mvnw'} -B -q spring-boot:test-run -Dspring-boot.test-run.main-class=io.github.arfathabbas.docassist.e2e.E2eApplication`,
      cwd: '../backend',
      url: 'http://localhost:8090/actuator/health',
      timeout: 300_000,
      reuseExistingServer: !process.env['CI'],
      stdout: 'ignore',
      stderr: 'pipe',
    },
    {
      command: 'npm start',
      cwd: '../frontend',
      url: 'http://localhost:4201',
      timeout: 180_000,
      reuseExistingServer: !process.env['CI'],
    },
  ],
});
