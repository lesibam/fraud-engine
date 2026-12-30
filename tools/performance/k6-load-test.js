import http from 'k6/http';
import { check, sleep } from 'k6';

// Configuration
export const options = {
  vus: 50,       // 50 concurrent virtual users
  duration: '5m', // 5-minute test duration
};

// Transaction types to test (covering all fraud categories)
const transactionTypes = [
  // Legitimate transactions
  {
    amount: 100,
    currency: 'ZAR',
    merchantCategory: '5812',
  },
  // High-value legitimate
  {
    amount: 5000,
    currency: 'ZAR',
    merchantCategory: '5812',
  },
  // Fraud patterns
  {
    amount: 25000.01,
    currency: 'ZAR',
    merchantCategory: '5812',
  },
  // Structuring pattern
  {
    amount: 23000,
    currency: 'ZAR',
    merchantCategory: '5812',
  },
];

// Common request body fields
const baseBody = {
  customerId: 'CUST-001',
  channel: 'CARD_NOT_PRESENT',
  deviceId: 'DEV-001',
  category: 'TRANSFER',
};

// ==========================================
// Default transaction (mid-range, should be ALLOW)
// ==========================================
const defaultTransaction = {
  transactionId: `LOAD-VU-${__VU}`,
  externalId: `LOAD-${__VU}-${__ITER}`,
  customerId: 'CUST-001',
  amount: 100.00,
  currency: 'ZAR',
  merchantId: 'MER-001',
  merchantCategoryCode: '5812',
  country: 'ZA',
  deviceId: 'DEV-001',
  category: 'TRANSFER',
};

// ==========================================
// Default request options
// ==========================================
const defaultOptions = {
  headers: {
    'Content-Type': 'application/json',
  },
};

// ==========================================
// Main vuser Default Function
// ==========================================
export default function () {
  // Send transaction to fraud engine
  const payload = JSON.stringify(defaultTransaction);

  const res = http.post(
    'http://localhost:8080/api/v1/evaluations',
    payload,
    defaultOptions
  );

  // Validation checks
  check(res, {
    'Status is 200': (r) => r.status === 200,
    'Fraud score present': (r) => r.json().fraudScore !== undefined,
    'Decision present': (r) => r.json().decision !== undefined,
    'Response time acceptable': (r) => r.timings.duration < 3000,
  });

  // Rate limiting - don't hammer the endpoint
  sleep(0.5);
}

// ==========================================
// Optional: Additional transaction types
// ==========================================
// Uncomment to test varied transaction patterns
//
// export const options = {
//   vus: 20,
//   duration: '2m',
// };
//
// export default function () {
//   // Test high-value transaction
//   const highValueBody = {
//     ...defaultTransaction,
//     amount: 25000.01,
//     transactionId: `HV-VU-${__VU}`,
//   };
//   http.post('http://localhost:8080/api/v1/evaluations', JSON.stringify(highValueBody), defaultOptions);
//   
//   // Test structuring pattern
//   const structuringBody = {
//     ...defaultTransaction,
//     amount: 23000,
//     transactionId: `STRUCT-VU-${__VU}`,
//   };
//   http.post('http://localhost:8080/api/v1/evaluations', JSON.stringify(structuringBody), defaultOptions);
//   
//   sleep(1);
// };
// K6EOF
echo "k6 load test script created"