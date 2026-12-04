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
  assert.match(container.textContent, /-9007199254740993/)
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

test('the proposal picker can reach pending stocktakes on later pages', async () => {
  const stocktakesApi = { async list({ page, size }) {
    return { page, size, totalElements: 21, totalPages: 2, items: [
      page === 0 ? { id: '69', stocktakeNo: 'ST-69', status: 'COMPLETED' }
        : { id: '70', stocktakeNo: 'ST-70', status: 'PENDING_APPROVAL' },
    ] }
  } }
  await act(async () => root.render(createElement(AdjustmentPage, {
    permissions: ['ADJUSTMENT_READ', 'ADJUSTMENT_PROPOSE'], currentUserId: '10', client, stocktakesApi,
  })))
  const button = label => [...container.querySelectorAll('button')].find(node => node.textContent.includes(label))
  await click(button('Tạo proposal từ kiểm kê'))
  assert.equal(container.querySelector('option[value="69"]'), null)
  await click(button('Trang sau'))
  assert.equal(container.querySelector('option[value="70"]').textContent, 'ST-70')
})
