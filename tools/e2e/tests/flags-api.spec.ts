import { test, expect } from '@playwright/test';
import { postEvaluation, uniqueCustomer } from './helpers';

test('keyset pagination traverses all flags for a customer exactly once', async ({ request }) => {
  const customerId = uniqueCustomer('API-PAGE');
  // Five flagged evaluations (amount-threshold each, plus velocity as history builds).
  for (let i = 0; i < 5; i++) {
    await postEvaluation(request, { customerId, amount: '30000.0000', country: 'ZA' });
  }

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

  expect(seenIds.length).toBeGreaterThanOrEqual(5);
  expect(new Set(seenIds).size).toBe(seenIds.length); // no repeats across pages
});

test('unknown flag id returns an RFC 9457 problem response', async ({ request }) => {
  const res = await request.get('/api/v1/flags/00000000-0000-7000-8000-000000000000');
  expect(res.status()).toBe(404);
  expect(res.headers()['content-type']).toContain('application/problem+json');
  const body = await res.json();
  expect(body.status).toBe(404);
});
