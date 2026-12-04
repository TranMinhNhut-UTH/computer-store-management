import assert from 'node:assert/strict'
import test from 'node:test'
import { createReportsClient } from './reports.js'

const summary = { grossRevenue: '0', returnValue: '9007199254740993', netRevenue: '-9007199254740993',
  quantitySold: '0', quantityReturned: '1', netQuantity: '-1' }
const report = { summary, items: [{ productId: '9007199254740993', sku: 'SKU-1', productName: 'Fixture',
  quantitySold: '0', quantityReturned: '1', netQuantity: '-1' }], page: 0, size: 20, totalElements: 1, totalPages: 1 }
const query = { fromDate: '2026-12-02', toDate: '2026-12-02' }

test('revenue client preserves signed exact amounts and paging', async () => {
  const client = createReportsClient(async path => {
    assert.equal(path, '/api/v1/reports/revenue?fromDate=2026-12-02&toDate=2026-12-02&page=0&size=20')
    return Response.json(report)
  })
  assert.deepEqual(await client.getRevenue(query), report)
})
test('revenue client rejects numeric amounts, inconsistent totals and forbidden access', async () => {
  for (const changed of [{ netRevenue: -9007199254740992 }, { netRevenue: '0' }]) {
    const client = createReportsClient(async () => Response.json({ ...report, summary: { ...summary, ...changed } }))
    await assert.rejects(client.getRevenue(query), { status: 502 })
  }
  const client = createReportsClient(async () => Response.json({ code: 'ACCESS_DENIED' }, { status: 403 }))
  await assert.rejects(client.getRevenue(query), { status: 403 })
})
