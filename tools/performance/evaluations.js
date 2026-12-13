// Sustained POST /api/v1/evaluations load (synchronous evaluation path).
//
// Scenarios (env SCENARIO=smoke|load|stress):
//   smoke   2 VUs, ~20s          — CI/quick sanity (strict thresholds)
//   steady  ramp to 10 VUs, hold — gentle sustained load for ~5m (soak-lite)
//   load    ramp to 25 VUs, ~2m  — sustained load; measured baselines in README.md
//   stress  ramp to 200 VUs      — find the knee; latency thresholds relaxed on purpose
//
// Measured on the dev VM (Docker Postgres/Kafka co-located): 50 VUs saturated the
// Hikari pool (p95 ~224ms, one 11-minute stall with JVM thread starvation), hence
// load is capped at 25 VUs. Engine-only timer stays ~3ms avg when uncontended.
//
// Run: see README.md (native k6 or the grafana/k6 docker image via run.sh).
import http from 'k6/http';
import { check } from 'k6';
import { BASE_URL, makeTransaction, kindForIteration, scenarioOptions } from './lib.js';

export const options = {
  ...scenarioOptions('evaluations', {
    smoke: [
      { duration: '5s', target: 2 },
      { duration: '15s', target: 2 },
      { duration: '5s', target: 0 },
    ],
    steady: [
      { duration: '30s', target: 10 },
      { duration: '4m', target: 10 },
      { duration: '30s', target: 0 },
    ],
    load: [
      { duration: '30s', target: 25 },
      { duration: '90s', target: 25 },
      { duration: '10s', target: 0 },
    ],
    stress: [
      { duration: '30s', target: 100 },
      { duration: '60s', target: 200 },
      { duration: '30s', target: 200 },
      { duration: '10s', target: 0 },
    ],
  }),
  // Per-scenario latency budgets (see header for measured rationale).
  thresholds: thresholdsForScenario(),
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
};

function thresholdsForScenario() {
  switch (__ENV.SCENARIO || 'smoke') {
    case 'steady':
      return {
        http_req_failed: ['rate<0.01'],
        http_req_duration: ['p(95)<300', 'p(99)<800'],
        checks: ['rate>0.99'],
      };
    case 'load':
      return {
        http_req_failed: ['rate<0.01'],
        http_req_duration: ['p(95)<300', 'p(99)<800'],
        checks: ['rate>0.99'],
      };
    case 'stress':
      return {
        http_req_failed: ['rate<0.05'],
        checks: ['rate>0.95'],
      };
    default: // smoke
      return {
        http_req_failed: ['rate<0.01'],
        http_req_duration: ['p(95)<100', 'p(99)<300'],
        checks: ['rate>0.99'],
      };
  }
}

const params = { headers: { 'Content-Type': 'application/json' } };

export default function () {
  const res = http.post(
    `${BASE_URL}/api/v1/evaluations`,
    JSON.stringify(makeTransaction(kindForIteration(__ITER))),
    params,
  );
  check(res, {
    'evaluation: status 200': (r) => r.status === 200,
    'evaluation: has decision': (r) => {
      try { return ['ALLOW', 'REVIEW', 'BLOCK'].includes(r.json('decision')); }
      catch (e) { return false; }
    },
  });
}
