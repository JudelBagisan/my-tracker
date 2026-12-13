// Read-only anonymous access checks; no user token, password, or fixture data needed.
import { readFile } from 'node:fs/promises';

let local = {};
try {
  const file = await readFile(new URL('../supabase.local.properties', import.meta.url), 'utf8');
  local = Object.fromEntries(file.split(/\r?\n/)
    .filter(line => line.includes('=') && !line.startsWith('#'))
    .map(line => [line.slice(0, line.indexOf('=')), line.slice(line.indexOf('=') + 1)]));
} catch (error) {
  if (error.code !== 'ENOENT') throw error;
}
const url = process.env.SUPABASE_URL ?? local.SUPABASE_URL;
const key = process.env.SUPABASE_PUBLISHABLE_KEY ?? local.SUPABASE_PUBLISHABLE_KEY;
if (!/^https:\/\/[a-z0-9-]+\.supabase\.co$/.test(url ?? '') || !key?.startsWith('sb_publishable_')) {
  throw new Error('Configure a hosted Supabase URL and publishable key. Do not use privileged keys.');
}

for (const endpoint of [
  '/rest/v1/profiles?select=id',
  '/rest/v1/activities?select=id',
  '/rest/v1/collections?select=id',
  '/rest/v1/memberships?select=collection_id',
  '/rest/v1/rpc/initialize_personal_collections',
  '/rest/v1/rpc/apply_activity',
  '/rest/v1/rpc/pull_activities',
  '/rest/v1/rpc/apply_expense',
  '/rest/v1/rpc/pull_expenses',
]) {
  const rpc = endpoint.includes('/rpc/');
  const params = endpoint.endsWith('/pull_activities') ? { p_calendar: null, p_after: 0, p_limit: 1 }
    : endpoint.endsWith('/apply_expense') || endpoint.endsWith('/apply_activity') ? { p_operation: null, p_change: {} }
    : endpoint.endsWith('/pull_expenses') ? { p_book: null, p_after: 0, p_limit: 1 } : {};
  const response = await fetch(url + endpoint, {
    method: rpc ? 'POST' : 'GET',
    headers: { apikey: key, 'Content-Type': 'application/json' },
    ...(rpc ? { body: JSON.stringify(params) } : {}),
    signal: AbortSignal.timeout(30_000),
  });
  const body = await response.json();
  if (![401, 403].includes(response.status) || body.code !== '42501') {
    throw new Error(`Anonymous access check failed for ${endpoint}: HTTP ${response.status}`);
  }
  console.log(`PASS ${endpoint}: HTTP ${response.status}, permission denied`);
}
