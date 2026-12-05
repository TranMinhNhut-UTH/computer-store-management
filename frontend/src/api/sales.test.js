import assert from 'node:assert/strict'
import test from 'node:test'
import { createSalesClient } from './sales.js'

const record = {
  id: '9007199254740993',
  orderNo: 'SAL-ABC123',
  status: 'DRAFT',
  customerId: null,
  customerName: null,
  notes: null,
  items: [{
    id: '12', productId: '9', sku: 'SKU-9', productName: 'Product',
    quantity: '3', unitPrice: '100', lineTotal: '300',
  }],
  totalAmount: '300',
  createdBy: 'sales',
  confirmedBy: null,
  confirmedAt: null,
  completedBy: null,
  completedAt: null,
  cancelledBy: null,
  cancelledAt: null,
  cancelReason: null,
  createdAt: '2026-12-01T10:00:00Z',
  updatedAt: '2026-12-01T10:00:00Z',
  allowedActions: ['SALE_UPDATE', 'SALE_CONFIRM'],
}

test('Sales list sends filters and keeps only known action hints', async () => {
  const client = createSalesClient(async (path, options) => {
    assert.equal(path, '/api/v1/sales-orders?page=1&size=20&status=DRAFT&from=2026-12-01T00%3A00&to=2026-12-02T00%3A00')
    assert.equal(options.credentials, 'same-origin')
    return Response.json({
      items: [record], page: 1, size: 20, totalPages: 2, totalElements: 21,
      allowedActions: ['SALE_CONFIRM', 'UNKNOWN', 'SALE_CREATE'],
    })
  })

  const page = await client.list({ page: 1, status: 'DRAFT', from: '2026-12-01T00:00', to: '2026-12-02T00:00' })
  assert.equal(page.items[0].id, record.id)
  assert.deepEqual(page.allowedActions, ['SALE_CREATE', 'SALE_CONFIRM'])
})

test('Sales writes obtain CSRF and preserve exact decimal strings', async () => {
  const calls = []
  const client = createSalesClient(async (path, options) => {
    calls.push([path, options])
    if (path === '/api/v1/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' })
    return Response.json(record)
  })
  await client.create({ customerId: null, notes: null })
  await client.addItem(record.id, { productId: '9', quantity: '9223372036854775807' })
  await client.updateItem(record.id, '12', { productId: '9', quantity: '3' })
  await client.deleteItem(record.id, '12')
  await client.confirm(record.id)
  await client.complete(record.id)
  await client.cancel(record.id, 'customer changed mind')

  const writes = calls.filter(([path]) => path !== '/api/v1/auth/csrf')
  assert.deepEqual(writes.map(([path, options]) => [path, options.method]), [
    ['/api/v1/sales-orders', 'POST'],
    [`/api/v1/sales-orders/${record.id}/items`, 'POST'],
    [`/api/v1/sales-orders/${record.id}/items/12`, 'PUT'],
    [`/api/v1/sales-orders/${record.id}/items/12`, 'DELETE'],
    [`/api/v1/sales-orders/${record.id}/confirm`, 'POST'],
    [`/api/v1/sales-orders/${record.id}/complete`, 'POST'],
    [`/api/v1/sales-orders/${record.id}/cancel`, 'POST'],
  ])
  assert.deepEqual(JSON.parse(writes[1][1].body), { productId: '9', quantity: '9223372036854775807' })
  assert.equal(writes[3][1].body, undefined)
  assert.deepEqual(JSON.parse(writes[6][1].body), { reason: 'customer changed mind' })
  assert.equal(writes[5][1].body, undefined)
  for (const [, options] of writes) assert.equal(options.headers['X-CSRF-TOKEN'], 'csrf')
})

test('Sales client rejects out-of-range IDs and malformed responses', async () => {
  let requests = 0
  const client = createSalesClient(async () => {
    requests++
    return Response.json({ ...record, totalAmount: 300 })
  })
  await assert.rejects(client.detail('9223372036854775808'), { status: 400 })
  await assert.rejects(client.detail('1;DROP'), { status: 400 })
  await assert.rejects(client.detail('1'), { status: 502 })
  assert.equal(requests, 1)
})
