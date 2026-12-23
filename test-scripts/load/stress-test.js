// Raises the event rate step by step and stops at the first step that fails. Run it with k6 (see test-scripts.md).
import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';

const BASE = __ENV.BASE_URL || 'http://app:8080';
const RATES = (__ENV.RATES || '50,100,200,400,800,1600').split(',').map(Number);
const STEP_SECONDS = Number(__ENV.STEP_SECONDS || 30);
const TENANTS = Number(__ENV.TENANTS || 1);
const JSON_HEADERS = { 'Content-Type': 'application/json' };

// One scenario per rate, so the summary shows the result of each step on its own line.
const scenarios = {};
const thresholds = {};
RATES.forEach((rate, step) => {
  const name = `rate_${rate}`;
  const startsAt = step * (STEP_SECONDS + 5);
  // Each step is judged only after its first 15 seconds, so a short spike at the start cannot stop the test.
  const delayAbortEval = `${startsAt + 15}s`;
  scenarios[name] = {
    executor: 'constant-arrival-rate',
    rate,
    timeUnit: '1s',
    duration: `${STEP_SECONDS}s`,
    startTime: `${startsAt}s`,
    preAllocatedVUs: 50,
    maxVUs: 1000,
  };
  // A step fails when 1% of requests fail or the slowest 5% take over a second.
  thresholds[`http_req_failed{scenario:${name}}`] = [{ threshold: 'rate<0.01', abortOnFail: true, delayAbortEval }];
  thresholds[`http_req_duration{scenario:${name}}`] = [{ threshold: 'p(95)<1000', abortOnFail: true, delayAbortEval }];
  // Dropped requests mean the rate could not be reached.
  thresholds[`dropped_iterations{scenario:${name}}`] = [`count<${rate}`];
});

export const options = { scenarios, thresholds };

// Each tenant gets one webhook, so TENANTS=10 means 10 different webhook configs.
export function setup() {
  const run = Date.now();
  const tenants = [];
  for (let i = 1; i <= TENANTS; i++) {
    const code = `LOAD_${run}_${i}`;
    const tenant = http.post(`${BASE}/tenants`, JSON.stringify({ name: `Load test ${i}`, code }), { headers: JSON_HEADERS });
    if (tenant.status !== 201) throw new Error(`Could not register tenant ${i}: ${tenant.status} ${tenant.body}`);
    const headers = { ...JSON_HEADERS, 'X-Tenant-ID': code, 'X-API-Key': tenant.json('apiKey') };

    // Without a receiver only ingestion is tested; with one, every event is also delivered.
    if (__ENV.RECEIVER_URL) {
      const body = { code: 'LOAD', url: __ENV.RECEIVER_URL, eventTypes: ['load.test'] };
      const hook = http.post(`${BASE}/webhooks`, JSON.stringify(body), { headers });
      if (hook.status !== 201) throw new Error(`Could not create the webhook of tenant ${i}: ${hook.status} ${hook.body}`);
    }
    tenants.push(headers);
  }
  return { tenants };
}

export default function ({ tenants }) {
  // Events are spread evenly over the tenants.
  const headers = tenants[exec.scenario.iterationInTest % tenants.length];
  const body = JSON.stringify({ eventType: 'load.test', payload: { n: exec.scenario.iterationInTest } });
  check(http.post(`${BASE}/events`, body, { headers }), { 'answered 202': (r) => r.status === 202 });
}
