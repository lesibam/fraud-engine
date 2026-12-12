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

test('rules panel renders a card per seeded rule with hit rates', async ({ page }) => {
  await page.goto('/');
  const cards = page.locator('article.rule-card');
  await expect(cards).toHaveCount(8, { timeout: 15_000 });
  await expect(page.locator('article.rule-card', { hasText: 'blocklist' })).toBeVisible();
  await expect(page.locator('article.rule-card', { hasText: 'Hit rate' }).first()).toBeVisible();
  // Every card has an enable checkbox and an ACTIVE/SHADOW mode select.
  await expect(page.locator('#enabled-blocklist')).toBeVisible();
  await expect(page.locator('#mode-blocklist')).toBeVisible();
});
