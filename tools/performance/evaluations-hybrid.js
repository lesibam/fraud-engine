// Hybrid k6 load test for fraud engine
// Tests fraud engine API via POST /api/v1/evaluations
// Integrates with Kafka consumer validation at kafka-consume.js
//
// Usage: ./run.sh evaluations-hybrid.js [smoke|load|stress]
// Env: BASE_URL (default http://localhost:11080), SCENARIO
//
// Note: This script sends transactions to the fraud engine API.
// A separate Kafka consumer (kafka-consume.js) validates the messages produced.
//
// The SCENARIO env var controls the load level (smoke/load/stress),
// following the same pattern as evaluations.js in this directory.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL, makeTransaction, kindForIteration } from './lib.js';

// Use the existing scenario system from lib.js
// The SCENARIO env var (set by run.sh) determines the load level
// smoke: 2 VUs, short duration
// load: 25 VUs, sustained load
// stress: 200 VUs, maximum load
// The lib.js scenarioOptions function handles the stage definitions

// Default function called per VU
export default function () {
  // Test fraud engine API with varied transaction patterns
  // kindForIteration cycles through different transaction types:
  // - 'benign': small ZA purchase (ALLOW expected)
  // - 'large': 30,000 ZAR (amount-threshold fires, REVIEW/BLOCK)
  // - 'blockled': KP country (blocklist fires, BLOCK)
  const kind = kindForIteration(__ITER);
  const res = http.post(
    `${BASE_URL}/api/v1/evaluations`,
    JSON.stringify(makeTransaction(kind)),
    { headers: { 'Content-Type': 'application/json' } },
  );
  
  // Validation checks (following existing pattern from evaluations.js)
  check(res, {
    'evaluation: status 200': (r) => r.status === 200,
    'evaluation: has decision': (r) => {
      try { return ['ALLOW', 'REVIEW', 'BLOCK'].includes(r.json('decision')); }
      catch (e) { return false; }
    },
    'evaluation: has fraudScore': (r) => {
      try { return r.json('fraudScore') !== undefined; }
      catch (e) { return false; }
    },
    'response time < 800ms': (r) => r.timings.duration < 800,
  });
  
  // Rate limiting between requests
  sleep(0.3);
}
