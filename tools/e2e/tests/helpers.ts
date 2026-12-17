import type { APIRequestContext } from '@playwright/test';

let counter = 0;

/** Unique customer id per call so tests never collide with seeded/demo data. */
export function uniqueCustomer(prefix = 'E2E'): string {
  counter += 1;
  return `${prefix}-${Date.now()}-${counter}`;
}

export interface EvaluationSeed {
  customerId: string;
  amount?: string;
  country?: string;
  externalId?: string;
  merchantId?: string;
  merchantCategoryCode?: string;
  channel?: string;
  occurredAt?: string;
  deviceId?: string;
  currency?: string;
  category?: string;
}

/**
 * POST one transaction to the synchronous evaluation API and return the parsed
 * EvaluationResponse. Defaults: 100 ZAR, ZA — benign unless overridden.
 */
export async function postEvaluation(
  request: APIRequestContext,
  seed: EvaluationSeed,
): Promise<any> {
  const externalId =
    seed.externalId || `E2E-${seed.customerId}-${Date.now()}-${Math.random()}`;
  const res = await request.post('/api/v1/evaluations', {
    // Bearer header exempts the request from the cookie-CSRF matcher (SecurityConfig);
    // local profile ignores the token value.
    headers: { Authorization: 'Bearer e2e-probe' },
    data: {
      externalId,
      customerId: seed.customerId,
      amount: seed.amount || '100.0000',
      currency: seed.currency || 'ZAR',
      merchantId: seed.merchantId || 'MER-E2E',
      merchantCategoryCode: seed.merchantCategoryCode || '5812',
      country: seed.country || 'ZA',
      channel: seed.channel || 'CARD_NOT_PRESENT',
      category: seed.category || 'ENTERTAINMENT',
      deviceId: seed.deviceId,
      occurredAt: seed.occurredAt || new Date().toISOString(),
    },
  });
  expectStatus200(res.status(), await res.text());
  return res.json();
}

function expectStatus200(status: number, body: string) {
  if (status !== 200) {
    throw new Error(`POST /evaluations expected 200, got ${status}: ${body.slice(0, 400)}`);
  }
}

/** GET a rule definition by id via the admin API. */
export async function getRule(request: APIRequestContext, ruleId: string): Promise<any> {
  const res = await request.get('/api/v1/rules');
  if (res.status() !== 200) throw new Error(`GET /rules -> ${res.status()}`);
  const rules = await res.json();
  const rule = rules.find((r: any) => r.ruleId === ruleId);
  if (!rule) throw new Error(`rule ${ruleId} not found in GET /rules`);
  return rule;
}

/** PUT a rule's enabled/mode (params preserved unless overridden). */
export async function putRule(
  request: APIRequestContext,
  ruleId: string,
  patch: { enabled?: boolean; mode?: string; params?: Record<string, unknown> },
): Promise<any> {
  const current = await getRule(request, ruleId);
  const res = await request.put(`/api/v1/rules/${ruleId}`, {
    headers: { Authorization: 'Bearer e2e-probe' },
    data: {
      enabled: patch.enabled ?? current.enabled,
      mode: patch.mode ?? current.mode,
      params: patch.params ?? current.params ?? {},
    },
  });
  if (res.status() !== 200) {
    throw new Error(`PUT /rules/${ruleId} -> ${res.status()}: ${(await res.text()).slice(0, 300)}`);
  }
  return res.json();
}
