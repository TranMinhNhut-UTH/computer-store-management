import assert from 'node:assert/strict'
import test from 'node:test'
import { createPaymentClient } from './payments.js'

const orderId = '9007199254740993'
const amount = '9007199254740993'
const requestKey = '00000000-0000-4000-8000-000000000001'
const payment = { paymentNo: 'PAY-R-123', amount, method: 'CASH', status: 'RECORDED', paidAt: '2026-12-04T00:00:00Z' }

test('payment requests preserve exact VND and send CSRF plus the caller retry key', async () => {
  const calls = []
  const client = createPaymentClient(async (url, options) => {
    calls.push({ url, options })
    return Response.json(url.endsWith('/csrf') ? { headerName: 'X-CSRF', token: 'fixture' }
      : { paymentNo: payment.paymentNo, payment, paidAmount: amount, outstandingAmount: '0', replayed: false }, { status: url.endsWith('/csrf') ? 200 : 201 })
  })
  const receipt = await client.record(orderId, { amount, method: 'CASH', requestKey })
  assert.equal(receipt.payment.amount, amount)
  assert.equal(calls[1].url, '/api/v1/sales-orders/' + orderId + '/payments')
  assert.equal(calls[1].options.headers['X-CSRF'], 'fixture')
  assert.equal(calls[1].options.headers['Idempotency-Key'], requestKey)
  assert.deepEqual(JSON.parse(calls[1].options.body), { amount, method: 'CASH' })
  await assert.rejects(client.record(orderId, { amount: 10, method: 'CASH', requestKey }), { status: 400 })
  assert.equal(calls.length, 2)
})

test('history rejects a response for a different order and preserves forbidden status', async () => {
  const history = { orderId, orderStatus: 'COMPLETED', orderTotal: amount, paidAmount: amount, outstandingAmount: '0',
    items: [payment], page: 0, size: 20, totalElements: 1, totalPages: 1 }
  const client = createPaymentClient(async () => Response.json(history))
  assert.deepEqual(await client.history(orderId), history)
  await assert.rejects(client.history('1'), { status: 502 })
  const forbidden = createPaymentClient(async () => Response.json({ code: 'ACCESS_DENIED' }, { status: 403 }))
  await assert.rejects(forbidden.history(orderId), { status: 403, code: 'ACCESS_DENIED' })
})
