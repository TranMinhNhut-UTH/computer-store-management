import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import newman from 'newman'

const collection = JSON.parse(readFileSync(new URL('CSM.postman_collection.json', import.meta.url)))
// Offline only: rejected setup must skip every primary request and every CSRF negotiation.
for (const variables of [
  { baseUrl: 'http://127.0.0.1:1', isolationAcknowledgement: '', testPassword: '' },
  { baseUrl: 'https://example.invalid', isolationAcknowledgement: 'I_ACCEPT_ISOLATED_CSM_TEST_DB', testPassword: 'unused' },
  { baseUrl: 'http://127.0.0.1:1', isolationAcknowledgement: 'I_ACCEPT_ISOLATED_CSM_TEST_DB', testPassword: '' },
]) {
  const summary = await new Promise((resolve, reject) => newman.run({ collection, bail: true,
    envVar: Object.entries(variables).map(([key, value]) => ({ key, value })), timeoutRequest: 1000 },
  (error, result) => error ? reject(error) : resolve(result)))
  assert.equal(summary.run.stats.requests.total, 0, 'Unsafe setup must send zero HTTP requests')
}
console.log('PASS: three offline collection safety guards; zero HTTP requests')
