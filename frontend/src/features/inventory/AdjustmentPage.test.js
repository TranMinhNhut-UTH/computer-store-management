import assert from 'node:assert/strict'
import { after, afterEach, before, beforeEach, test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { act, createElement } from 'react'

let dom, server, createRoot, root, container, AdjustmentPage, calls, client
const adjustment = { id: '80', adjustmentNo: 'ADJ-80', status: 'PENDING', reason: 'Count variance', proposedById: '10',
  proposedBy: 'warehouse', approvedBy: null, proposedAt: '2026-12-04T05:00:00Z', approvedAt: null,
  stocktakeId: '70', stocktakeNo: 'ST-70', items: [{ id: '81', productId: '9', sku: 'SKU-9', productName: 'Product 9', quantityDelta: '-9007199254740993' }] }

before(async () => {
  dom = new JSDOM('<!doctype html><html><body></body></html>', { url: 'http://localhost:5173/adjustments' })
  for (const name of ['window', 'document', 'HTMLElement']) Object.defineProperty(globalThis, name, { configurable: true, value: dom.window[name] })
  globalThis.IS_REACT_ACT_ENVIRONMENT = true
  ;({ createRoot } = await import('react-dom/client'))
  globalThis.fetch = async () => { throw new Error('Real network is forbidden') }
  server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom' })
  AdjustmentPage = (await server.ssrLoadModule('/src/features/inventory/AdjustmentPage.jsx')).AdjustmentPage
})

beforeEach(() => {
  calls = []
  client = {
    async list(query) { return { items: [{ id: '80', adjustmentNo: 'ADJ-80', status: 'PENDING', reason: 'Count variance',
      proposedBy: 'warehouse', proposedAt: adjustment.proposedAt, stocktakeId: '70' }], page: query.page, size: 20, totalElements: 1, totalPages: 1 } },
    async detail() { return adjustment },
    async approve(id) { calls.push(['approve', id]); return { ...adjustment, status: 'APPROVED', approvedBy: 'manager' } },
    async propose(id, values) { calls.push(['propose', id, values]); return adjustment },
  }
  container = document.body.appendChild(document.createElement('div')); root = createRoot(container)
})
afterEach(async () => { await act(async () => root.unmount()); container.remove() })
after(async () => { await server.close(); dom.window.close() })

async function click(element) {
  assert.ok(element)
  await act(async () => { element.click(); await new Promise(resolve => setTimeout(resolve, 0)) })
}
async function render(permissions, currentUserId = '20') {
  await act(async () => root.render(createElement(AdjustmentPage, { permissions, currentUserId, client,
    stocktakesApi: { async list() { return { items: [{ id: '70', stocktakeNo: 'ST-70', status: 'PENDING_APPROVAL' }] } } } })))
}

test('approval action is hidden for the proposal author but available to a distinct approver', async () => {
  await render(['ADJUSTMENT_READ', 'ADJUSTMENT_APPROVE'], '10')
  await click([...container.querySelectorAll('button')].find(button => button.textContent.includes('Chi tiết')))
  assert.match(container.textContent, /-9\.007\.199\.254\.740\.993/)
  assert.equal([...container.querySelectorAll('button')].some(button => button.textContent.includes('Duyệt')), false)
  await click([...container.querySelectorAll('button')].find(button => button.textContent.includes('Quay lại danh sách')))

  await act(async () => root.render(createElement(AdjustmentPage, { permissions: ['ADJUSTMENT_READ', 'ADJUSTMENT_APPROVE'],
    currentUserId: '20', client, stocktakesApi: { async list() { return { items: [] } } } })))
  await click([...container.querySelectorAll('button')].find(button => button.textContent.includes('Chi tiết')))
  await click([...container.querySelectorAll('button')].find(button => button.textContent.includes('Duyệt')))
  assert.deepEqual(calls.at(-1), ['approve', '80'])
})

test('reject and cancel are hidden without their specific grants', async () => {
  await render(['ADJUSTMENT_READ', 'ADJUSTMENT_APPROVE'])
  await click([...container.querySelectorAll('button')].find(button => button.textContent.includes('Chi tiết')))
  assert.equal([...container.querySelectorAll('button')].some(button => /Từ chối|Hủy/.test(button.textContent)), false)
})

test('only a different actor sees Reject and only the proposer sees Cancel', async () => {
  const permissions = ['ADJUSTMENT_READ', 'ADJUSTMENT_REJECT', 'ADJUSTMENT_CANCEL']
  const button = label => [...container.querySelectorAll('button')].find(node => node.textContent === label)
  await render(permissions, '10')
  await click(button('Chi tiết'))
  assert.equal(button('Từ chối'), undefined)
  assert.ok(button('Hủy đề xuất'))
  await click(button('Quay lại danh sách'))
  await render(permissions, '20')
  await click(button('Chi tiết'))
  assert.equal(button('Hủy đề xuất'), undefined)
  await click(button('Từ chối'))
  assert.match(container.textContent, /Số phiếu kiểm kê lại/)
  assert.ok(button('Xác nhận từ chối'))
})

test('the proposal picker loads later pages, excludes pending proposals and previews exact variances', async () => {
  const reads = [], detailReads = []
  const headers = [
    ...Array.from({ length:99 }, (_, index) => ({ id:String(100 + index), stocktakeNo:'ST-' + (100 + index), status:'COMPLETED' })),
    { id:'70', stocktakeNo:'ST-70', status:'PENDING_APPROVAL' },
    { id:'71', stocktakeNo:'ST-71', status:'PENDING_APPROVAL' },
  ]
  const stocktake = {
    id:'71', stocktakeNo:'ST-71', status:'PENDING_APPROVAL', performedBy:'warehouse',
    startedAt:'2026-12-04T04:00:00Z', completedAt:null, notes:null,
    items:[
      { id:'711', productId:'9', sku:'SKU-9', productName:'Product 9', systemQuantity:'9007199254740994', countedQuantity:'1', variance:'-9007199254740993', restrictionStatus:'WAITING_FOR_ADJUSTMENT' },
      { id:'712', productId:'10', sku:'SKU-10', productName:'Product 10', systemQuantity:'2', countedQuantity:'5', variance:'3', restrictionStatus:'WAITING_FOR_ADJUSTMENT' },
      { id:'713', productId:'11', sku:'SKU-11', productName:'Product 11', systemQuantity:'4', countedQuantity:'4', variance:'0', restrictionStatus:'RELEASED' },
    ],
  }
  const stocktakesApi = {
    async list({ page, size }) {
      reads.push({ page, size })
      return { page, size, totalElements:headers.length, totalPages:Math.ceil(headers.length / size),
        items:headers.slice(page * size, (page + 1) * size) }
    },
    async detail(id) { detailReads.push(id); assert.equal(id, '71'); return stocktake },
  }
  const list = client.list
  client.list = async query => ({ ...await list(query), size:query.size })
  await act(async () => root.render(createElement(AdjustmentPage, {
    permissions: ['ADJUSTMENT_READ', 'ADJUSTMENT_PROPOSE'], currentUserId: '10', client, stocktakesApi,
  })))
  const button = label => [...container.querySelectorAll('button')].find(node => node.textContent.includes(label))
  await click(button('Tạo phiếu điều chỉnh'))
  assert.deepEqual(reads, [{ page:0, size:100 }, { page:1, size:100 }])
  assert.deepEqual(detailReads, ['71'])
  assert.equal(container.querySelector('option[value="100"]'), null)
  assert.equal(container.querySelector('option[value="70"]'), null)
  assert.equal(container.querySelector('option[value="71"]').textContent, 'ST-71')
  assert.match(container.textContent, /1 phiếu kiểm kê đủ điều kiện/)
  await act(async () => {
    const select = container.querySelector('select')
    select.value = '71'
    select.dispatchEvent(new window.Event('change', { bubbles:true }))
  })
  const preview = container.querySelector('[aria-label="Xem trước điều chỉnh"]')
  assert.equal(preview.querySelectorAll('tbody tr').length, 2)
  const cells = [...preview.querySelector('tbody tr').children].map(cell => cell.textContent)
  assert.deepEqual(cells, ['SKU-9Product 9', '9007199254740994', '1', '-9.007.199.254.740.993'])
  assert.match(preview.textContent, /SKU-10Product 1025\+3/)
  assert.equal(preview.querySelectorAll('input,select,textarea').length, 0)
  assert.equal(calls.length, 0)
})
