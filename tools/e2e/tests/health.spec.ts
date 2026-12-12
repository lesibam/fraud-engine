import { test, expect } from '@playwright/test';
import { postEvaluation, uniqueCustomer } from './helpers';

test('actuator health is UP', async ({ request }) => {
  const res = await request.get('/actuator/health');
  expect(res.status()).toBe(200);
  const body = await res.json();
  expect(body.status).toBe('UP');
});

test('prometheus endpoint exposes fraud meters', async ({ request }) => {
  // Counters are registered lazily on first use — evaluate something first so
  // this spec also passes when run in isolation on a fresh instance.
  await postEvaluation(request, { customerId: uniqueCustomer('HEALTH-METRICS') });
  const res = await request.get('/actuator/prometheus');
  expect(res.status()).toBe(200);
  const text = await res.text();
  expect(text).toContain('fraud_rule_evaluations');
  expect(text).toContain('fraud_evaluation_duration');
});
