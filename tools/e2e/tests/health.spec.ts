import { test, expect } from '@playwright/test';

test('actuator health is UP', async ({ request }) => {
  const res = await request.get('/actuator/health');
  expect(res.status()).toBe(200);
  const body = await res.json();
  expect(body.status).toBe('UP');
});

test('prometheus endpoint exposes fraud meters', async ({ request }) => {
  const res = await request.get('/actuator/prometheus');
  expect(res.status()).toBe(200);
  const text = await res.text();
  expect(text).toContain('fraud_rule_evaluations');
  expect(text).toContain('fraud_evaluation_duration');
});
