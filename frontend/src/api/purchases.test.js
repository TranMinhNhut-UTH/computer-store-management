import assert from 'node:assert/strict'
import test from 'node:test'
import { createPurchaseClient } from './purchases.js'

const record = {
  id: '9007199254740993',
  documentNo: 'PUR-ABC123',
  status: 'DRAFT',
  supplierId: '4',
  supplierName: 'Supplier',
  notes: null,
  items: [{
    id: '12', productId: '9', sku: 'SKU-9', productName: 'Product',
    quantity: '3', unitCost: '100', lineTotal: '300',
  }],
  totalAmount: '300',
  createdBy: 'warehouse',
  confirmedBy: null,
  cancelledBy: null,
  confirmedAt: null,
  cancelledAt: null,
  createdAt: '2026-12-01T10:00:00Z',
  updatedAt: '2026-12-01T10:00:00Z',
  allowedActions: ['PURCHASE_UPDATE', 'PURCHASE_CONFIRM', 'PURCHASE_CANCEL'],
}

test('Purchase list sends status and UTC range filters and keeps only known action hints', async () => {
  const client = createPurchaseClient(async (path, options) => {
    assert.equal(path, '/api/v1/purchases?page=1&size=20&status=DRAFT&from=2026-12-01T00%3A00&to=2026-12-02T00%3A00')
    assert.equal(options.credentials, 'same-origin')
    return Response.json({
      items: [record], page: 1, size: 20, totalPages: 2, totalElements: 21,
      allowedActions: ['PURCHASE_CANCEL', 'UNKNOWN', 'PURCHASE_CANCEL', 'PURCHASE_CREATE'],
    })
  })

  const page = await client.list({
    page: 1, status: 'DRAFT', from: '2026-12-01T00:00', to: '2026-12-02T00:00',
  })
  assert.equal(page.items[0].id, record.id)
  assert.deepEqual(page.allowedActions, ['PURCHASE_CREATE', 'PURCHASE_CANCEL'])
})

test('Purchase writes obtain a fresh CSRF token and preserve exact decimal strings', async () => {
  const calls = []
  const client = createPurchaseClient(async (path, options) => {
    calls.push([path, options])
    if (path === '/api/v1/auth/csrf') {
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: `token-${calls.length}` })
    }
    return Response.json(record)
  })

  await client.create({ supplierId: '4', notes: null })
  await client.update(record.id, { supplierId: '4', notes: 'Updated' })
  await client.addItem(record.id, { productId: '9', quantity: '9223372036854775807', unitCost: '9999999999999999999' })
  await client.updateItem(record.id, '12', { productId: '9', quantity: '3', unitCost: '100' })
  await client.deleteItem(record.id, '12')
  await client.confirm(record.id)
  await client.cancel(record.id, 'Duplicate')

  const writes = calls.filter(([path]) => path !== '/api/v1/auth/csrf')
  assert.equal(writes.length, 7)
  assert.deepEqual(writes.map(([path, options]) => [path, options.method]), [
    ['/api/v1/purchases', 'POST'],
    [`/api/v1/purchases/${record.id}`, 'PUT'],
    [`/api/v1/purchases/${record.id}/items`, 'POST'],
    [`/api/v1/purchases/${record.id}/items/12`, 'PUT'],
    [`/api/v1/purchases/${record.id}/items/12`, 'DELETE'],
    [`/api/v1/purchases/${record.id}/confirm`, 'POST'],
    [`/api/v1/purchases/${record.id}/cancel`, 'POST'],
  ])
  assert.deepEqual(JSON.parse(writes[2][1].body), {
    productId: '9', quantity: '9223372036854775807', unitCost: '9999999999999999999',
  })
  assert.equal(writes[4][1].body, undefined)
  assert.deepEqual(JSON.parse(writes[6][1].body), { reason: 'Duplicate' })
  for (const [, options] of writes) assert.ok(options.headers['X-CSRF-TOKEN'].startsWith('token-'))
})

test('Purchase client rejects invalid identifiers and malformed API payloads', async () => {
  let requests = 0
  const client = createPurchaseClient(async () => {
    requests++
    return Response.json({ ...record, totalAmount: 300 })
  })

  await assert.rejects(client.detail('9223372036854775808'), { status: 400 })
  await assert.rejects(client.detail('1;DROP'), { status: 400 })
  await assert.rejects(client.detail('1'), { status: 502 })
  assert.equal(requests, 1)
})
