import { test, expect } from '@playwright/test';
import { postEvaluation, uniqueCustomer } from './helpers';

test('operator UI renders all three panels', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Fraud Engine', level: 1 })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Live flags' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Rules' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Test a transaction' })).toBeVisible();
});

test('live flags panel shows a freshly flagged transaction and expands evidence', async ({
  page,
  request,
}) => {
  const customerId = uniqueCustomer('UI-FLAGS');
  // Blocklisted country + huge amount => two flags for this customer.
  const evaluation = await postEvaluation(request, {
    customerId,
    amount: '30000.0000',
    country: 'KP',
  });
  expect(evaluation.decision).toBe('BLOCK');
  expect(evaluation.flags.length).toBeGreaterThanOrEqual(2);

  await page.goto('/');
  // The flags table polls every 3s; allow for one poll cycle.
  const row = page.locator('#flags-body tr', { hasText: customerId });
  await expect(row.first()).toBeVisible({ timeout: 20_000 });

  await row.first().click();
  const evidence = page.locator('#flags-body pre').first();
  await expect(evidence).toBeVisible();
  const evidenceText = await evidence.innerText();
  expect(evidenceText).toMatch(/threshold|matched|country/i);
});

test('flags table paginates forward and back', async ({ page }) => {
  await page.goto('/');
  await expect(page.locator('#flags-pageinfo')).toHaveText('Page 1');
  await expect(page.locator('#flags-prev')).toBeDisabled();
  await expect(page.locator('#flags-next')).toBeEnabled();
  const firstPageRow = page.locator('#flags-body tr.flag-row').first();
  await expect(firstPageRow).toBeVisible({ timeout: 20_000 });
  const firstRowText = await firstPageRow.innerText();

  await page.locator('#flags-next').click();
  await expect(page.locator('#flags-pageinfo')).toHaveText('Page 2', { timeout: 15_000 });
  await expect(page.locator('#flags-prev')).toBeEnabled();
  // Different content on page 2 than page 1.
  await expect(page.locator('#flags-body tr.flag-row').first()).not.toHaveText(firstRowText);

  await page.locator('#flags-prev').click();
  await expect(page.locator('#flags-pageinfo')).toHaveText('Page 1', { timeout: 15_000 });
});

test('detection lab: sliders drive the gauge and rule explanations expand', async ({ page }) => {
  await page.goto('/#lab');
  await expect(page.getByRole('heading', { name: 'Detection Lab' })).toBeVisible();
  await expect(page.locator('#lab-decision')).toHaveText('ALLOW');

  // Big amount alone: amount-threshold fires (+35 -> REVIEW).
  await page.locator('#lab-amount').evaluate((el) => {
    (el as HTMLInputElement).value = '30000';
    el.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await expect(page.locator('#lab-score')).toHaveText('35');
  await expect(page.locator('#lab-decision')).toHaveText('REVIEW');

  // Blocklisted country adds blocklist (+60 -> BLOCK at 95).
  await page.locator('#lab-country').selectOption('KP');
  await expect(page.locator('#lab-score')).toHaveText('95');
  await expect(page.locator('#lab-decision')).toHaveText('BLOCK');

  // Expanding a rule shows its plain-English explanation.
  await page.locator('#lab-rule-velocity-count .lab-rule-head').click();
  await expect(page.locator('#lab-rule-velocity-count .lab-rule-head')).toContainText('trying again and again');
  await expect(page.locator('#lab-rule-velocity-count .lab-rule-detail')).toContainText('tapped over and over');
  await expect(page.locator('#lab-rule-velocity-count .lab-rule-detail')).toContainText('Why fraudsters do this');
  await expect(page.locator('#lab-rule-velocity-count .lab-rule-detail')).toContainText('Common innocent reasons');
});

test('detection lab: story playthrough ends blocked', async ({ page }) => {
  await page.goto('/#lab');
  await page.locator('#lab-play').click();
  await expect(page.locator('#lab-decision')).toHaveText('BLOCK', { timeout: 20_000 });
  await expect(page.locator('#lab-story')).toContainText('Blocked');
});

test('ai view: stage explorer and live config status', async ({ page }) => {
  await page.goto('/#ai');
  await expect(page.getByRole('heading', { name: 'AI & ML' })).toBeVisible();
  await expect(page.locator('#ai-mode-current')).toContainText(/ML (OFF|SHADOW|ACTIVE)/, { timeout: 15_000 });
  // Stage 4 (ML score) explains SHADOW mode.
  await page.locator('.ai-stage-btn[data-stage="3"]').click();
  await expect(page.locator('#ai-stage-detail')).toContainText('SHADOW');
  await expect(page.locator('#ai-stage-detail')).toContainText('gradient-boosting');
  // Modes are documented.
  await expect(page.locator('.ai-modes')).toContainText('ACTIVE');
});

test('architecture view: diagram nodes explain components', async ({ page }) => {
  await page.goto('/#architecture');
  await expect(page.getByRole('heading', { name: 'How everything fits together' })).toBeVisible();
  await page.locator('[data-comp="engine"]').click();
  await expect(page.locator('#arch-detail')).toContainText('RuleEngineImpl');
  await page.locator('[data-comp="keycloak"]').click();
  await expect(page.locator('#arch-detail')).toContainText('PKCE');
  await expect(page.locator('#arch-detail')).toContainText('setup-keycloak');
  await expect(page.locator('.scope-table').first()).toContainText('fraud:admin');
});

test('auth: secure mode shows login and starts PKCE flow', async ({ page }) => {
  await page.route('**/auth/config', async (route) => {
    await route.fulfill({
      contentType: 'application/json',
      body: JSON.stringify({
        authEnabled: true,
        issuer: 'https://issuer.example/realms/fraud',
        clientId: 'fraud-ui',
        scopes: ['openid', 'fraud:read', 'fraud:write', 'fraud:admin'],
      }),
    });
  });
  await page.goto('/');
  // Everything sits behind the gate until authenticated.
  await expect(page.locator('#auth-gate')).toBeVisible({ timeout: 15_000 });
  await expect(page.locator('#gate-login')).toBeVisible();
  const login = page.locator('#login-btn');
  await expect(login).toBeVisible({ timeout: 15_000 });
  // Capture the outgoing authorize request (navigation to the fake issuer then fails).
  // Click the gate's own button — the overlay covers the topbar by design.
  const authorizeUrl = page.waitForRequest((r) => r.url().includes('issuer.example'), { timeout: 15_000 });
  await page.locator('#gate-login').click().catch(() => { /* expected: fake issuer is unreachable */ });
  const req = await authorizeUrl;
  expect(req.url()).toContain('/protocol/openid-connect/auth');
  expect(req.url()).toContain('code_challenge=');
  expect(req.url()).toContain('code_challenge_method=S256');
  expect(req.url()).toContain('client_id=fraud-ui');
});

test('rules panel renders a card per seeded rule with hit rates', async ({ page, request }) => {
  await page.goto('/');
  const cards = page.locator('article.rule-card');
  // Count derived from the API (8 code rules + declarative YAML rules) — not hard-coded.
  const rulesRes = await request.get('/api/v1/rules');
  expect(rulesRes.status()).toBe(200);
  const seededCount = (await rulesRes.json()).length;
  expect(seededCount).toBeGreaterThanOrEqual(8);
  await expect(cards).toHaveCount(seededCount, { timeout: 15_000 });
  await expect(page.locator('article.rule-card', { hasText: 'blocklist' })).toBeVisible();
  await expect(page.locator('article.rule-card', { hasText: 'Hit rate' }).first()).toBeVisible();
  // Every card has an enable checkbox and an ACTIVE/SHADOW mode select.
  await expect(page.locator('#enabled-blocklist')).toBeVisible();
  await expect(page.locator('#mode-blocklist')).toBeVisible();
});
