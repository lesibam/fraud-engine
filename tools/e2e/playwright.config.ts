import { defineConfig } from '@playwright/test';

/**
 * E2E tests run against a live fraud-engine instance (UI + API).
 *
 * Start the stack first (see README.md):
 *   docker compose up -d --wait
 *   mvn -q -DskipTests package && java -jar target/fraud-engine-1.0.0-SNAPSHOT.jar
 *     --spring.profiles.active=local
 * If nothing is listening on BASE_URL, Playwright will try to boot the packaged
 * jar itself (webServer below) — set POSTGRES_PORT if Postgres is not on 15432.
 */
const baseURL = process.env.E2E_BASE_URL || 'http://localhost:11080';

export default defineConfig({
  testDir: './tests',
  timeout: 60_000,
  expect: { timeout: 10_000 },
  // Tests share one server and toggle global rule state — never parallel.
  workers: 1,
  fullyParallel: false,
  retries: 0,
  // G8: HTML report (playwright-report/, gitignored; open manually via `npm run show-report`)
  // alongside the console reporter — open:'never' keeps `npm test` non-interactive.
  reporter: process.env.CI
    ? [['github'], ['html', { open: 'never' }]]
    : [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL,
    trace: 'retain-on-failure', // traces only on failure (keeps CI artefacts small)
    screenshot: 'only-on-failure',
  },
  webServer: {
    command:
      'java -jar ../../target/fraud-engine-1.0.0-SNAPSHOT.jar --spring.profiles.active=local',
    url: `${baseURL}/actuator/health`,
    reuseExistingServer: true,
    timeout: 120_000,
    env: {
      DB_URL:
        process.env.DB_URL ||
        `jdbc:postgresql://localhost:${process.env.POSTGRES_PORT || '15432'}/fraud`,
    },
  },
});
