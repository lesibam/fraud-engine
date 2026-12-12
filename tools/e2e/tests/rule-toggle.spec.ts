import { test, expect } from '@playwright/test';
import { getRule, postEvaluation, putRule, uniqueCustomer } from './helpers';

/**
 * Rule administration has global effect on the shared test instance.
 * Each test restores the original state in a finally block.
 */

test('disabling amount-threshold via the UI stops it firing (no restart)', async ({
  page,
  request,
}) => {
  const ruleId = 'amount-threshold';
  const original = await getRule(request, ruleId);
  try {
    await page.goto('/');
    const checkbox = page.locator(`#enabled-${ruleId}`);
    await expect(checkbox).toBeVisible({ timeout: 15_000 });
    if (original.enabled) await checkbox.uncheck();
    await expect(page.locator('#rules-status')).toContainText(`${ruleId} updated`, {
      timeout: 15_000,
    });

    const evaluation = await postEvaluation(request, {
      customerId: uniqueCustomer('UI-TOGGLE'),
      amount: '30000.0000',
      country: 'ZA',
    });
    expect(evaluation.flags.map((f: any) => f.ruleId)).not.toContain(ruleId);
  } finally {
    await putRule(request, ruleId, { enabled: original.enabled, mode: original.mode });
  }
});

test('SHADOW mode: blocklist flags persist but do not affect the decision', async ({
  page,
  request,
}) => {
  const ruleId = 'blocklist';
  const original = await getRule(request, ruleId);
  const customerId = uniqueCustomer('UI-SHADOW');
  try {
    await page.goto('/');
    const mode = page.locator(`#mode-${ruleId}`);
    await expect(mode).toBeVisible({ timeout: 15_000 });
    await mode.selectOption('SHADOW');
    await expect(page.locator('#rules-status')).toContainText(`${ruleId} updated`, {
      timeout: 15_000,
    });

    // Small KP transaction: only blocklist would fire; in SHADOW it must not score.
    const evaluation = await postEvaluation(request, { customerId, amount: '100.0000', country: 'KP' });
    expect(evaluation.totalScore).toBe(0);
    expect(evaluation.decision).toBe('ALLOW');
    const shadowFlag = (evaluation.flags || []).find((f: any) => f.ruleId === ruleId);
    expect(shadowFlag, 'shadow blocklist flag should be persisted').toBeTruthy();
    expect(shadowFlag.shadow).toBe(true);
  } finally {
    await putRule(request, ruleId, { enabled: original.enabled, mode: original.mode });
  }
});
