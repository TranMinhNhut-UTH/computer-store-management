import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createDirectoryClient } from './directory.js'
import { createRefundClient } from './refunds.js'
const page = items => ({ items, page: 0, size: 20, totalElements: items.length, totalPages: items.length ? 1 : 0 })
const receipt = { refundNo: 'RF', amount: '9007199254740993', method: 'CASH', refundedAt: '2026-12-07T00:00:00Z', orderId: '1', returnId: '7' }
test('Directory uses only two authenticated GET APIs and exposes denied catalog entries', async () => {
  const calls = []
  const api = createDirectoryClient(async (url, options) => { calls.push([url, options]); return Response.json(url.endsWith('/roles') ? [{ code: 'ADMIN', name: 'Admin', permissions: ['ROLE_READ'] }] : { items: [{ code: 'PAYMENT_VOID', policyStatus: 'DENIED', registered: false, grantedRoles: [] }] }) })
  const result = await api.read(); assert.equal(calls.length, 2); assert.equal(result.items[0].policyStatus, 'DENIED')
  for (const [, options] of calls) { assert.equal(options.method ?? 'GET', 'GET'); assert.equal(options.credentials, 'same-origin') }
})
test('Refund client validates returned document scope and preserves precision', async () => {
  const calls = []; const client = createRefundClient(async (url, options) => { calls.push([url, options]); return Response.json(page([receipt])) })
  assert.equal((await client.history('1', '7')).items[0].amount, receipt.amount)
  assert.equal(calls[0][0], '/api/v1/sales-orders/1/returns/7/refunds?page=0&size=20')
  await assert.rejects(client.history('1', '8'), error => error.status === 502)
  await assert.rejects(client.history('0'), error => error.status === 400)
})
test('Refund client rejects unsafe numbers and malformed timestamps', async () => {
  for (const bad of [{ ...receipt, amount: 123 }, { ...receipt, refundedAt: 123 }]) {
    await assert.rejects(createRefundClient(async () => Response.json(page([bad]))).history('1'), error => error.status === 502)
  }
})
