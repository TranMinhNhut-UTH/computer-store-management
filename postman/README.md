# CSM Postman / Newman acceptance

`CSM.postman_collection.json`: 9 folders, 118 primary requests. Covers Authentication, four roles and a second Sales actor provisioned through Staff API, Catalog/Partners, Purchase stock-in, Sales/Payment/Complete/Cancel, Returns/refund/restock, Inventory, Stocktake/Adjustment and Reports. IDs, unique codes and UUID v4 payment keys are generated per run; repeated runs create additional isolated test documents without name conflicts.

## Safety and credentials

Never use computer_store_dev or production. The collection skips requests on unsafe setup (three offline checks assert zero HTTP requests) and defaults to **deny**: `isolationAcknowledgement` and `testPassword` are empty. For Postman import the collection/environment, confirm that the configured loopback server uses an isolated DB, set `isolationAcknowledgement=I_ACCEPT_ISOLATED_CSM_TEST_DB`, and supply the demo-only password privately (Vault/local secret value, never export it). Keep all requests in collection order. Use `admin.demo`, `manager.demo`, `sales.demo`, `warehouse.demo` from the demo/CI bootstrap. No credentials are committed.

Postman/Newman maintains session cookies. The collection negotiates a fresh XOR CSRF token before every mutation, including login/logout; no-CSRF and invalid-CSRF requests deliberately return 403. Successful login rotates the session/CSRF state. Initial logout accepts 204 if signed in or 401 if already anonymous; all business requests have exact expected statuses. Payment replay reuses the same Idempotency-Key; a new payment uses a different key.

## Windows verified demo

Start the isolated demo using [the runbook](../docs/demo-runbook.md). The Node runner independently verifies its actual named pipe/datadir/TCP-off and that baseUrl matches the demo readiness file before any requests.

```powershell
Push-Location postman
npm ci
Pop-Location
$env:CSM_DEMO_STATE = Join-Path $env:LOCALAPPDATA 'CSM-Demo-Integrated-V1' # your running state
$env:CSM_API_BASE_URL = 'http://127.0.0.1:15174'
$env:CSM_API_ALLOW_MUTATIONS = 'true'
$apiPassword = Read-Host 'Demo-only password' -AsSecureString
try {
  ([System.Net.NetworkCredential]::new('', $apiPassword)).Password | node postman/run-newman.mjs
  if ($LASTEXITCODE -ne 0) { throw 'Newman acceptance failed; inspect reports before retry' }
} finally {
  Remove-Item Env:CSM_API_ALLOW_MUTATIONS -ErrorAction SilentlyContinue
}
```

No password in arguments/history/files. The automated acceptance state from 06/12 uses its private DPAPI credential; the demo runbook explains how to pipe it without printing. Tests mutate only the verified demo. Do not automatically rerun failed mutations; inspect committed state first. New runs use new identities/codes; fixtures are retained for inspection, not deleted from an unrelated database.

## Reports and assertions

`reports/newman-cli.txt`, `newman.json`, `newman.xml` are CLI, JSON and JUnit reports from the actual Newman run. **Raw Newman JSON is intentionally not exported:** it contains request bodies, cookies and CSRF tokens. The runner serializes only request names, statuses, assertion results and counters; deduplicates internal CSRF executions when reporting primary assertions. No environment export. Reports/node_modules/private environments are ignored by Git.

DEP-008 uses a baseline for the current Vietnamese day. Expected deltas: gross +2,000; return +2,000; net 0; sold +2; returned +2; net units 0. Paid/zero-money cancellation must not alter recognized revenue. A two-unit return restocks only one unit; final Adjustment adds one unit. New SKU stock follows 0 → 10 Purchase → 8 Sale → 9 Return → 9 after Cancel reversals → 10 Adjustment. Exact quantities/money remain strings. Fail-fast stops the run on unexpected behavior.

Concurrency/atomic rollback and UTC/P07 clock boundaries remain real MySQL Java integration tests, not simulated by sequential Newman calls. UI behavior remains frontend regression/browser evidence. Newman is complementary coverage, not a replacement.

## Linux CI and dependencies

The API job uses a fresh loopback-bound MySQL 8.0.46 service at port 33306, schema `csm_ci`, and `scripts/ci/CiDatabase.java`. It requires GitHub Actions context plus an explicit target, refuses existing schemas, applies actual V1/V12–V18 SQL and explicitly registered V19/V20/V21 Java migrations, seeds only accounts/reference data with the existing demo fixture, verifies 61 runtime permissions/85 grants, and emits an attestation before application startup. History truthfully omits guarded V2–V11. It never runs a production migration runner or edits historical SQL/history. Application user has only SELECT/INSERT/UPDATE/DELETE on csm_ci; random runtime credentials are masked and never exported as artifacts. Service container and own app PID are cleaned up by Actions.

Newman **6.2.3** is exact-pinned with lockfile; compatible transitive patches are pinned with overrides and verified by the complete collection. Upstream Faker and csv-parse advisories still require a compatible Postman SDK update (major overrides break the SDK); this trusted collection does not use Faker templates or CSV iteration data. Do not execute untrusted collections/data or supply real credentials. This tooling dependency limitation is not presented as an all-clear audit.

Regenerate the JSON after editing `build-collection.mjs`: `npm run generate`. Keep empty secret values. Local evidence at introduction: 118 collection requests / 194 HTTP requests including CSRF / 302 assertions PASS; CI evidence must be checked from the real Actions run, never inferred from local results.

Final V1: [rollout V19→V20](../docs/final-v1-authorization-rollout.md). UAT Phase 1 adds V21: four Manager-only reactivation grants; the demo and CI history has eleven truthful versions (1, 12–21), 64 catalog codes, 61 runtime permissions, and 85 grants.
