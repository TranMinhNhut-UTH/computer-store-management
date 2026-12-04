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
