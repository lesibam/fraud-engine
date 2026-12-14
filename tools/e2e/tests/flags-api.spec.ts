import { test, expect } from '@playwright/test';
import { postEvaluation, uniqueCustomer } from './helpers';

test('keyset pagination traverses all flags for a customer exactly once', async ({ request }) => {
  const customerId = uniqueCustomer('API-PAGE');
  // Flagged evaluations spanning four DISTINCT rules. (AUD-06 changed this test's
  // original generator — five identical amount-threshold evals — because repeat
  // flags for the same (customer, rule) are now suppressed for 60 min at
  // persistence; distinct rules keep >=4 persisted flags so limit=2 pagination
  // still exercises the cursor across multiple pages.)
  const at = (min: number) => new Date(Date.UTC(2026, 11, 14, 12, min, 0)).toISOString();
  await postEvaluation(request, { customerId, amount: '30000.0000', country: 'ZA', occurredAt: at(0) }); // amount-threshold
  await postEvaluation(request, { customerId, amount: '24000.0000', country: 'ZA', occurredAt: at(1) }); // velocity-amount (54k/1h)
  await postEvaluation(request, { customerId, amount: '24000.0000', country: 'ZA', occurredAt: at(2) }); // structuring build-up
  await postEvaluation(request, { customerId, amount: '24000.0000', country: 'ZA', occurredAt: at(3) }); // structuring build-up
  await postEvaluation(request, { customerId, amount: '24000.0000', country: 'ZA', occurredAt: at(4) }); // structuring fires
  await postEvaluation(request, { customerId, amount: '100.0000', country: 'KP', occurredAt: at(5) }); // blocklist

  const seenIds: string[] = [];
  let cursor: string | undefined;
  let pages = 0;
  for (;;) {
    const qs = new URLSearchParams({
      customerId,
      limit: '2',
      includeShadow: 'true',
    });
    if (cursor) qs.set('cursor', cursor);
    const res = await request.get(`/api/v1/flags?${qs}`);
    expect(res.status()).toBe(200);
    const page = await res.json();
    pages += 1;
    for (const item of page.items) {
      expect(item.customerId).toBe(customerId);
      seenIds.push(item.flagId);
    }
    if (!page.hasMore) {
      expect(page.nextCursor ?? null).toBeFalsy();
      break;
    }
    cursor = page.nextCursor;
    expect(cursor, 'hasMore=true must carry a nextCursor').toBeTruthy();
    if (pages > 20) throw new Error('pagination did not terminate');
  }

  expect(seenIds.length).toBeGreaterThanOrEqual(4);
  expect(pages).toBeGreaterThanOrEqual(2); // cursor genuinely exercised (limit=2)
  expect(new Set(seenIds).size).toBe(seenIds.length); // no repeats across pages
});

test('unknown flag id returns an RFC 9457 problem response', async ({ request }) => {
  const res = await request.get('/api/v1/flags/00000000-0000-7000-8000-000000000000');
  expect(res.status()).toBe(404);
  expect(res.headers()['content-type']).toContain('application/problem+json');
  const body = await res.json();
  expect(body.status).toBe(404);
});
