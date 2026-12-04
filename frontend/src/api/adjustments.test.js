import test from 'node:test'
import assert from 'node:assert/strict'
import { createAdjustmentClient } from './adjustments.js'
import { ApiError } from './client.js'

test('adjustment list sends P05 pagination and invalid IDs fail locally', async () => {
  let requested
  const client = createAdjustmentClient(async url => {
    requested = url
    return { ok: true, status: 200, json: async () => ({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }) }
  })
  await client.list()
  assert.equal(requested, '/api/v1/adjustments?page=0&size=20')
  await assert.rejects(() => client.detail('0'), ApiError)
})

test('reject and cancel send CSRF and preserve the complete decision payload', async () => {
  const calls = []
  const client = createAdjustmentClient(async (url, options) => {
    calls.push({ url, options })
    const payload = url.endsWith('/csrf')
      ? { headerName: 'X-CSRF-TOKEN', token: 'fixture' }
      : { id: '9007199254740993', items: [] }
    return { ok: true, status: 200, json: async () => payload }
  })
  const id = '9007199254740993'
  await client.reject(id, { reason: 'Miscount', recountStocktakeNo: 'ST-RECOUNT' })
  await client.cancel(id, { reason: 'Replace proposal' })
  assert.deepEqual(calls.map(call => call.url), [
    '/api/v1/auth/csrf', `/api/v1/adjustments/${id}/reject`,
    '/api/v1/auth/csrf', `/api/v1/adjustments/${id}/cancel`,
  ])
  assert.equal(calls[1].options.headers['X-CSRF-TOKEN'], 'fixture')
  assert.equal(calls[3].options.headers['X-CSRF-TOKEN'], 'fixture')
  assert.deepEqual(JSON.parse(calls[1].options.body), { reason: 'Miscount', recountStocktakeNo: 'ST-RECOUNT' })
  assert.deepEqual(JSON.parse(calls[3].options.body), { reason: 'Replace proposal' })
})
