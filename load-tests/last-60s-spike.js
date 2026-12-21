import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

// Architectural characteristic metrics (docs/ARCHITECTURE_SPEC.md §1):
//   - Bid validation & broadcast: p95 < 200ms, p99 < 500ms
//   - Catalog browsing & search:  p95 < 500ms
//   - Fault tolerance:            0% server (5xx) errors
const bidDuration = new Trend('bid_duration', true);
const browseDuration = new Trend('browse_duration', true);
const serverErrorRate = new Rate('server_error_rate');
const bidsAccepted = new Counter('bids_accepted');
const bidsConflict = new Counter('bids_conflict');

const BASE_URL = __ENV.BASE_URL || 'http://api-gateway:8080';
const PROFILE = (__ENV.PROFILE || 'local').toLowerCase();
const TARGET_AUCTION_ID = __ENV.AUCTION_ID || '';

// Two profiles:
//   PROFILE=spec  -> full spec target: 2,000 active users & 500 bids/sec in the final 60s
//   PROFILE=local -> laptop-friendly Docker Compose verification (40 browsers + 30 bids/sec for 15s)
const isSpec = PROFILE === 'spec';

export const options = {
  scenarios: {
    catalog_browsers: {
      executor: 'ramping-vus',
      exec: 'browseCatalog',
      startVUs: isSpec ? 100 : 10,
      stages: isSpec
        ? [
            { duration: '15s', target: 1000 },
            { duration: '45s', target: 2000 },
            { duration: '10s', target: 0 },
          ]
        : [
            { duration: '3s', target: 25 },
            { duration: '12s', target: 40 },
            { duration: '2s', target: 0 },
          ],
    },
    final_60s_bidders: {
      executor: 'constant-arrival-rate',
      exec: 'placeLiveBid',
      rate: isSpec ? 500 : 30,
      timeUnit: '1s',
      duration: isSpec ? '60s' : '15s',
      preAllocatedVUs: isSpec ? 400 : 30,
      maxVUs: isSpec ? 1200 : 80,
    },
  },
  thresholds: {
    bid_duration: ['p(95)<200', 'p(99)<500'],
    browse_duration: ['p(95)<500'],
    server_error_rate: ['rate==0'],
  },
};

function vuHeaders(vuId) {
  const ip = `10.${Math.floor(vuId / 250) % 250}.${(vuId % 250) + 1}`;
  return {
    'Content-Type': 'application/json',
    'X-Forwarded-For': ip,
    Authorization: `Bearer muna:k6-collector-${vuId}`,
  };
}

export function setup() {
  if (TARGET_AUCTION_ID) {
    return { auctionId: TARGET_AUCTION_ID };
  }
  // Pick the longest-running open auction (e.g. the 60-day seeded anchor lot) from catalog-service.
  const res = http.get(`${BASE_URL}/api/auctions?size=20`);
  if (res.status !== 200) {
    throw new Error(`Setup failed: GET /api/auctions returned ${res.status}`);
  }
  const page = res.json();
  if (!page.items || page.items.length === 0) {
    throw new Error('Setup failed: no open auctions found in catalog-service');
  }
  const target = page.items[page.items.length - 1];
  return { auctionId: target.auctionId };
}

export function browseCatalog() {
  const headers = vuHeaders(__VU);
  const query = __ITER % 2 === 0 ? '' : '?q=Oil';
  const res = http.get(`${BASE_URL}/api/auctions${query}`, { headers });
  browseDuration.add(res.timings.duration);
  serverErrorRate.add(res.status >= 500);
  check(res, { 'catalog returns 200': (r) => r.status === 200 });
  sleep(0.25);
}

export function placeLiveBid(data) {
  const headers = vuHeaders(__VU);
  // Read current price and submit an escalating bid (realistic concurrent contention).
  const stateRes = http.get(`${BASE_URL}/api/auctions/${data.auctionId}`, { headers });
  if (stateRes.status !== 200) {
    serverErrorRate.add(stateRes.status >= 500);
    return;
  }
  const current = Number(stateRes.json('currentPrice') || 100);
  const nextBid = Number((current + 1 + (__VU % 25)).toFixed(2));

  const bidRes = http.post(
    `${BASE_URL}/api/auctions/${data.auctionId}/bids`,
    JSON.stringify({ bidderId: `k6-collector-${__VU}`, amount: nextBid }),
    { headers },
  );

  bidDuration.add(bidRes.timings.duration);
  const is5xx = bidRes.status >= 500;
  serverErrorRate.add(is5xx);

  if (bidRes.status === 201) {
    bidsAccepted.add(1);
  } else if (bidRes.status === 409) {
    // Expected under simultaneous multi-user contention (SELECT ... FOR UPDATE serialization).
    bidsConflict.add(1);
  }

  check(bidRes, {
    'bid handled cleanly (201 accepted or 409 outraced)': (r) => r.status === 201 || r.status === 409,
  });
}
