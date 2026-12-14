import { test, expect } from '@playwright/test';
import * as fs from 'node:fs';
import * as path from 'node:path';
import { postEvaluation } from './helpers';

/**
 * Synthetic benchmark (tools/e2e/benchmark/, generator seed 20261214):
 * 500 scenarios / 10 families / 2,500 events, 450 suspicious + 50 legitimate.
 *
 * Event→transaction mapping (engine ingests categorized transactions only):
 *   evaluated: card_payment, merchant_payment, eft_out, withdrawal, refund
 *   skipped (counted, not transactions in this engine's contract):
 *     eft_in, deposit, salary_payment (inbound), card_decline (no declined-txn
 *     ingestion), login / profile_change / beneficiary_add / employee events /
 *     record_change / manual_adjustment / approval / reversal / account_opening /
 *     device_registration / balance_check (non-transaction activity — see
 *     RULE_CATALOGUE_GAP_ANALYSIS).
 * Channel map: pos/branch→CARD_PRESENT, online→CARD_NOT_PRESENT, mobile→MOBILE_WALLET.
 * Merchant MCC from the benchmark merchant category; eft_out merchant = beneficiary id.
 *
 * Classification: a scenario is "detected" iff any evaluated event returns
 * REVIEW or BLOCK. Metrics (confusion matrix, precision/recall/FPR, per-family
 * detection) are attached to the test report. Sampled by default (every 10th
 * scenario = 50) to keep the suite fast; BENCHMARK_FULL=1 runs all 500.
 *
 * The generator's templates sample amounts randomly — they are NOT crafted to
 * trigger (or avoid) specific rules, and labels are template-level, not ground
 * truth. Floors below are characterization baselines for this synthetic set,
 * to be tightened as scenario templates become realistic (see benchmark README).
 */

const DATASET = path.join(__dirname, '..', 'benchmark', 'financial_fraud_test_pack', 'full_dataset.json');

const EVALUATED_TYPES = new Set(['card_payment', 'merchant_payment', 'eft_out', 'withdrawal', 'refund']);
const CHANNEL_MAP: Record<string, string> = {
  pos: 'CARD_PRESENT', branch: 'CARD_PRESENT',
  online: 'CARD_NOT_PRESENT', mobile: 'MOBILE_WALLET',
};
const MCC_MAP: Record<string, string> = {
  retail: '5411', groceries: '5411', travel: '4722',
  electronics: '5732', professional_services: '8999',
};

interface BenchEvent {
  event_id: string; event_type: string; amount: number; timestamp: string;
  channel: string; device_id: string; merchant_id: string | null; beneficiary_id: string | null;
}
interface BenchScenario {
  scenario_id: string; family: string; expected_classification: string;
  customer_id: string; events: BenchEvent[];
}

test('synthetic benchmark: classification agreement vs expected labels', async ({ request }, testInfo) => {
  test.setTimeout(600_000);
  const dataset = JSON.parse(fs.readFileSync(DATASET, 'utf-8'));
  const customers = new Map<string, any>(dataset.customers.map((c: any) => [c.customer_id, c]));
  const merchants = new Map<string, any>(dataset.merchants.map((m: any) => [m.merchant_id, m]));

  const full = process.env.BENCHMARK_FULL === '1';
  const scenarios: BenchScenario[] = full
    ? dataset.scenarios
    : dataset.scenarios.filter((_: BenchScenario, i: number) => i % 10 === 0);

  // Unique per run so re-runs against a long-lived DB don't hit external_id dedupe
  // or stale per-customer history from previous benchmark executions.
  const runStamp = Date.now().toString(36);

  async function runScenario(scn: BenchScenario) {
    const customer = customers.get(scn.customer_id);
    const customerId = `${scn.customer_id}-R${runStamp}`;
    let evaluated = 0;
    let detected = false;
    const ruleIds = new Set<string>();
    for (const ev of scn.events) {
      if (!EVALUATED_TYPES.has(ev.event_type)) continue;
      evaluated += 1;
      const merchantId = ev.merchant_id || ev.beneficiary_id || 'MER-BENCH';
      const mcc = MCC_MAP[merchants.get(merchantId)?.category] || '5812';
      const resp = await postEvaluation(request, {
        customerId,
        externalId: `${ev.event_id}-${runStamp}`,
        amount: String(ev.amount),
        currency: 'ZAR',
        merchantId,
        merchantCategoryCode: mcc,
        country: customer?.country || 'ZA',
        channel: CHANNEL_MAP[ev.channel] || 'CARD_NOT_PRESENT',
        occurredAt: ev.timestamp,
        deviceId: ev.device_id,
      });
      if (resp.decision === 'REVIEW' || resp.decision === 'BLOCK') detected = true;
      for (const f of resp.flags || []) ruleIds.add(f.ruleId);
    }
    return {
      scenarioId: scn.scenario_id,
      family: scn.family,
      expected: scn.expected_classification,
      detected,
      evaluated,
      ruleIds: [...ruleIds].sort(),
    };
  }

  // 5 scenarios in flight (bounded to avoid overwhelming the shared dev Postgres
  // with parallel aggregate queries); events within a scenario stay sequential.
  const results: Awaited<ReturnType<typeof runScenario>>[] = [];
  for (let i = 0; i < scenarios.length; i += 5) {
    results.push(...await Promise.all(scenarios.slice(i, i + 5).map(runScenario)));
  }

  // Scenarios with zero transaction-type events (e.g. all INSIDER employee-activity
  // sequences) are not evaluable by a transaction engine — reported separately,
  // never silently counted as false negatives.
  const evaluable = results.filter(r => r.evaluated > 0);
  const notEvaluable = results.filter(r => r.evaluated === 0);
  const tp = evaluable.filter(r => r.expected === 'suspicious' && r.detected).length;
  const fn = evaluable.filter(r => r.expected === 'suspicious' && !r.detected).length;
  const fp = evaluable.filter(r => r.expected === 'legitimate' && r.detected).length;
  const tn = evaluable.filter(r => r.expected === 'legitimate' && !r.detected).length;
  const precision = tp + fp > 0 ? tp / (tp + fp) : 1;
  const recall = tp + fn > 0 ? tp / (tp + fn) : 1;
  const fpr = fp + tn > 0 ? fp / (fp + tn) : 0;

  const byFamily: Record<string, { total: number; detected: number }> = {};
  for (const r of results) {
    byFamily[r.family] ??= { total: 0, detected: 0 };
    byFamily[r.family].total += 1;
    if (r.detected) byFamily[r.family].detected += 1;
  }
  const ruleFireCounts: Record<string, number> = {};
  for (const r of results) for (const id of r.ruleIds) ruleFireCounts[id] = (ruleFireCounts[id] ?? 0) + 1;

  const metrics = {
    sampledScenarios: results.length,
    evaluableScenarios: evaluable.length,
    notEvaluableScenarios: notEvaluable.map(r => ({ scenarioId: r.scenarioId, family: r.family })),
    evaluatedEvents: results.reduce((a, r) => a + r.evaluated, 0),
    tp, fn, fp, tn,
    precision: +precision.toFixed(3), recall: +recall.toFixed(3), fpr: +fpr.toFixed(3),
    byFamily, ruleFireCounts,
    missed: evaluable.filter(r => r.expected === 'suspicious' && !r.detected).map(r => r.scenarioId),
    falseAlarms: evaluable.filter(r => r.expected === 'legitimate' && r.detected)
      .map(r => ({ scenarioId: r.scenarioId, ruleIds: r.ruleIds })),
  };
  console.log('BENCHMARK METRICS ' + JSON.stringify(metrics, null, 1));
  await testInfo.attach('benchmark-metrics', {
    body: JSON.stringify(metrics, null, 2), contentType: 'application/json',
  });

  // Structural assertions: every sampled scenario was actually evaluated through the engine.
  expect(results.length).toBe(full ? 500 : 50);
  expect(metrics.evaluatedEvents).toBeGreaterThan(0);
  // INSIDER family has no transaction events by construction — the scope boundary is asserted, not hidden.
  expect(notEvaluable.every(r => r.family === 'INSIDER')).toBe(true);
  expect(evaluable.length).toBeGreaterThan(0);

  // Characterization floors (synthetic templates, not validated labels — see header).
  // Recalibrate deliberately when scenario templates become realistic.
  expect(recall, `recall ${recall}`).toBeGreaterThanOrEqual(0.30);
  expect(precision, `precision ${precision}`).toBeGreaterThanOrEqual(0.50);
});
