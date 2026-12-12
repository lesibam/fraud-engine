// Shared helpers for fraud-engine k6 performance tests.
// Imported by evaluations.js / flags-read.js (relative import, k6 ES modules).

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:11080';

export function scenarioOptions(name, stagesByScenario) {
  const stages = stagesByScenario[__ENV.SCENARIO || 'smoke'];
  if (!stages) {
    throw new Error(`unknown SCENARIO='${__ENV.SCENARIO}'; expected one of ${Object.keys(stagesByScenario).join(', ')}`);
  }
  return {
    scenarios: {
      [name]: { executor: 'ramping-vus', stages, gracefulRampDown: '5s' },
    },
  };
}

let seq = 0;

/**
 * A categorized transaction payload for POST /api/v1/evaluations.
 * `kind` selects the traffic mix:
 *  - 'benign'  small ZA purchase (usually ALLOW)
 *  - 'large'   30,000 ZAR (amount-threshold fires)
 *  - 'blocked' KP country (blocklist fires)
 * externalId is always unique (the API stores one evaluation per externalId).
 * Customers come from a small pool so history/velocity paths are exercised.
 */
export function makeTransaction(kind) {
  seq += 1;
  const payload = {
    externalId: `k6-${__VU}-${__ITER}-${Date.now()}-${seq}`,
    customerId: `K6-CUST-${__VU % 20}`,
    amount: '120.0000',
    currency: 'ZAR',
    merchantId: 'MER-K6',
    merchantCategoryCode: '5812',
    country: 'ZA',
    channel: 'CARD_NOT_PRESENT',
    category: 'ENTERTAINMENT',
    occurredAt: new Date().toISOString(),
  };
  if (kind === 'large') payload.amount = '30000.0000';
  if (kind === 'blocked') payload.country = 'KP';
  return payload;
}

export function kindForIteration(iter) {
  const r = iter % 10;
  if (r < 7) return 'benign';
  if (r < 9) return 'large';
  return 'blocked';
}
