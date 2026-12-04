import assert from 'node:assert/strict'
import { after, afterEach, before, beforeEach, test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { act, createElement } from 'react'

let dom, server, createRoot, root, container, StocktakePage, calls, client
const waiting = { id: '70', stocktakeNo: 'ST-70', status: 'IN_PROGRESS', performedBy: 'warehouse',
  startedAt: '2026-12-04T05:00:00Z', completedAt: null, notes: null,
  items: [{ id: '71', productId: '9', sku: 'SKU-9', productName: 'Product 9', systemQuantity: '9007199254740993',
    countedQuantity: null, variance: null, snapshotAt: '2026-12-04T05:00:00Z', countedAt: null,
    restrictionStatus: 'WAITING_FOR_COUNT' }] }

before(async () => {
  dom = new JSDOM('<!doctype html><html><body></body></html>', { url: 'http://localhost:5173/stocktake' })
  for (const name of ['window', 'document', 'HTMLElement', 'FormData']) {
    Object.defineProperty(globalThis, name, { configurable: true, value: dom.window[name] })
  }
  globalThis.IS_REACT_ACT_ENVIRONMENT = true
  ;({ createRoot } = await import('react-dom/client'))
  globalThis.fetch = async () => { throw new Error('Real network is forbidden') }
  server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom' })
  StocktakePage = (await server.ssrLoadModule('/src/features/inventory/StocktakePage.jsx')).StocktakePage
})

beforeEach(() => {
  calls = []
  client = {
    async list(query) { calls.push(['list', query]); return { items: [{ id: '70', stocktakeNo: 'ST-70', status: 'IN_PROGRESS',
      performedBy: 'warehouse', startedAt: waiting.startedAt, completedAt: null }], page: query.page, size: 20, totalElements: 1, totalPages: 1 } },
    async detail(id) { calls.push(['detail', id]); return waiting },
    async start(values) { calls.push(['start', values]); return waiting },
    async count(...values) { calls.push(['count', ...values]); return { ...waiting, items: [{ ...waiting.items[0], countedQuantity: '9007199254740994', variance: '1', restrictionStatus: 'WAITING_FOR_ADJUSTMENT' }] } },
  }
  container = document.body.appendChild(document.createElement('div'))
  root = createRoot(container)
})

afterEach(async () => { await act(async () => root.unmount()); container.remove() })
after(async () => { await server.close(); dom.window.close() })

async function click(element) {
  assert.ok(element)
  await act(async () => { element.click(); await new Promise(resolve => setTimeout(resolve, 0)) })
}
async function change(selector, value) {
  const element = container.querySelector(selector); assert.ok(element)
  await act(async () => {
    Object.getOwnPropertyDescriptor(Object.getPrototypeOf(element), 'value').set.call(element, value)
    element.dispatchEvent(new window.Event('input', { bubbles: true }))
  })
}
async function render(permissions = ['STOCKTAKE_READ', 'STOCKTAKE_START', 'STOCKTAKE_COUNT']) {
  await act(async () => root.render(createElement(StocktakePage, { permissions, client,
    productsApi: { async list() { return { items: [{ id: '9', sku: 'SKU-9', name: 'Product 9' }], page: 0, size: 100, totalElements: 1, totalPages: 1 } } } })))
}

test('stocktake detail keeps BIGINT quantities exact and records a count through the client', async () => {
  await render()
  await click([...container.querySelectorAll('button')].find(button => button.textContent.includes('Chi tiết')))
  assert.match(container.textContent, /9007199254740993/)
  await change('input[name="countedQuantity"]', '9007199254740994')
  await click([...container.querySelectorAll('button')].find(button => button.textContent.includes('Ghi số đếm')))
  assert.deepEqual(calls.find(call => call[0] === 'count'), ['count', '70', '9', '9007199254740994'])
  assert.match(container.textContent, /Đang khóa · chờ điều chỉnh/)
})

test('stocktake start is hidden without its permission', async () => {
  await render(['STOCKTAKE_READ'])
  assert.equal([...container.querySelectorAll('button')].some(button => button.textContent.includes('Bắt đầu kiểm kê')), false)
})
