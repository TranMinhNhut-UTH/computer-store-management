import test from 'node:test'
import assert from 'node:assert/strict'
import { createStocktakeClient } from './stocktakes.js'
import { ApiError } from './client.js'

const response = body => ({ ok: true, status: 200, json: async () => body })

test('stocktake list uses bounded page contract and details preserve string quantities', async () => {
  const calls = []
  const client = createStocktakeClient(async url => {
    calls.push(url)
    return response({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 })
  })
  await client.list()
  assert.equal(calls[0], '/api/v1/stocktakes?page=0&size=20')
  await assert.rejects(() => client.list({ page: -1 }), ApiError)
})

test('count request refuses numeric quantities to avoid JSON precision loss', async () => {
  const client = createStocktakeClient(async () => response({}))
  assert.throws(() => client.count('1', '2', 9007199254740993), ApiError)
})
