// Read-path load: the operator UI's traffic pattern — polling GET /flags,
// loading GET /rules, and fetching one flag by id.
// Use SCENARIO=smoke|load (see README.md). Read load should stay fast even
// while evaluations are being written (run evaluations.js concurrently).
import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL, scenarioOptions } from './lib.js';

export const options = {
  ...scenarioOptions('flags-read', {
    smoke: [
      { duration: '5s', target: 2 },
      { duration: '15s', target: 2 },
      { duration: '5s', target: 0 },
    ],
    load: [
      { duration: '20s', target: 20 },
      { duration: '60s', target: 20 },
      { duration: '10s', target: 0 },
    ],
  }),
  // /flags and /flags/{id} are indexed keyset/point lookups (~2-12ms measured).
  // /rules merges full-window hit-stats aggregates (30d by default) whose cost
  // grows with table size (measured ~110ms at ~84k evaluations; seq-scan plan
  // because the window covers most rows). Budgets reflect that mix; watch the
  // per-endpoint checks if you tighten them.
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<250', 'p(99)<500'],
    checks: ['rate>0.99'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
};

let cachedFlagId = null;

export default function () {
  const flags = http.get(`${BASE_URL}/api/v1/flags?limit=25&includeShadow=true`);
  check(flags, { 'flags: status 200': (r) => r.status === 200 });

  if (!cachedFlagId) {
    try {
      const items = flags.json('items');
      if (items && items.length > 0) cachedFlagId = items[0].flagId;
    } catch (e) { /* no flags yet — evaluations.js may not have run */ }
  }
  if (cachedFlagId) {
    const one = http.get(`${BASE_URL}/api/v1/flags/${cachedFlagId}`);
    check(one, {
      'flag by id: status 200': (r) => r.status === 200,
      'flag by id: id matches': (r) => {
        try { return r.json('flagId') === cachedFlagId; } catch (e) { return false; }
      },
    });
  }

  const rules = http.get(`${BASE_URL}/api/v1/rules`);
  check(rules, {
    'rules: status 200': (r) => r.status === 200,
    'rules: 8 rules present': (r) => {
      try { return r.json().length >= 8; } catch (e) { return false; }
    },
  });

  sleep(0.2); // UI polls flags every 3s per browser; 0.2s keeps read pressure visible
}
