import assert from 'node:assert/strict'
import test from 'node:test'
import { createSalesReturnsClient } from './salesReturns.js'

const record = {
  id: '9007199254740993',
  returnNo: 'RT-ABC123',
  orderId: '4',
  orderNo: 'SAL-ABC123',
  status: 'DRAFT',
  reason: 'Unopened item',
  items: [{
    id: '11',
    salesOrderItemId: '12',
    productId: '9',
    sku: 'SKU-9',
    productName: 'Product',
    soldQuantity: '3',
    previouslyReturnedQuantity: '0',
    quantity: '2',
    restockQuantity: '1',
    unitRefundAmount: '125',
    lineRefundAmount: '250',
  }],
  totalRefundAmount: '250',
  createdBy: 'sales',
  confirmedBy: null,
  confirmedAt: null,
  cancelledBy: null,
  cancelledAt: null,
  cancelReason: null,
  createdAt: '2026-12-01T10:00:00Z',
  updatedAt: '2026-12-01T10:00:00Z',
  allowedActions: ['RETURN_UPDATE', 'RETURN_CANCEL'],
}

test('Return reads validate the collection and retain decimal-string IDs', async () => {
  const client = createSalesReturnsClient(async path => {
    assert.equal(path, '/api/v1/sales-orders/4/returns')
    return Response.json([record])
  })

  assert.deepEqual(await client.list('4'), [record])
  await assert.rejects(client.list('9223372036854775808'), { status: 400 })
})

test('Return mutations use CSRF and only send supported fields', async () => {
  const calls = []
  const client = createSalesReturnsClient(async (path, options = {}) => {
    calls.push([path, options])
    if (path === '/api/v1/auth/csrf') {
      return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' })
    }
    return Response.json(record)
  })

  await client.create('4', { reason: 'Unopened item', ignored: 'not sent' })
  await client.update('4', record.id, { reason: 'Changed reason' })
  await client.addItem('4', record.id, {
    salesOrderItemId: '12', quantity: '2', restockQuantity: '1',
  })
  await client.updateItem('4', record.id, '11', {
    salesOrderItemId: '12', quantity: '1', restockQuantity: '0',
  })
  await client.deleteItem('4', record.id, '11')
  await client.confirm('4', record.id)
  await client.cancel('4', record.id, 'Customer changed mind')

  const writes = calls.filter(([path]) => path !== '/api/v1/auth/csrf')
  assert.deepEqual(writes.map(([path, options]) => [path, options.method]), [
    ['/api/v1/sales-orders/4/returns', 'POST'],
    [`/api/v1/sales-orders/4/returns/${record.id}`, 'PUT'],
    [`/api/v1/sales-orders/4/returns/${record.id}/items`, 'POST'],
    [`/api/v1/sales-orders/4/returns/${record.id}/items/11`, 'PUT'],
    [`/api/v1/sales-orders/4/returns/${record.id}/items/11`, 'DELETE'],
    [`/api/v1/sales-orders/4/returns/${record.id}/confirm`, 'POST'],
    [`/api/v1/sales-orders/4/returns/${record.id}/cancel`, 'POST'],
  ])
  assert.deepEqual(JSON.parse(writes[0][1].body), { reason: 'Unopened item' })
  assert.equal(writes[4][1].body, undefined)
  assert.deepEqual(JSON.parse(writes[6][1].body), { reason: 'Customer changed mind' })
  for (const [, options] of writes) assert.equal(options.headers['X-CSRF-TOKEN'], 'csrf')
})

test('Return client rejects malformed identifiers and response records', async () => {
  let requests = 0
  const client = createSalesReturnsClient(async () => {
    requests++
    return Response.json({ ...record, totalRefundAmount: 250 })
  })

  await assert.rejects(client.detail('4', '0'), { status: 400 })
  await assert.rejects(client.detail('4', '1;DROP'), { status: 400 })
  await assert.rejects(client.list('4'), { status: 502 })
  assert.equal(requests, 1)
})
