import assert from 'node:assert/strict'
import { after, afterEach, before, beforeEach, test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { act, createElement } from 'react'

let dom, server, createRoot, root, container, SalesPage, calls, client
const customer = { id: '4', code: 'CUS-4', fullName: 'Customer Four' }
const product = { id: '9', sku: 'SKU-9', name: 'Product Nine' }
const draft = {
  id: '9007199254740993', orderNo: 'SAL-ABC123', status: 'DRAFT', customerId: null,
  customerName: null, notes: null, items: [], totalAmount: '0', createdBy: 'sales',
  confirmedBy: null, confirmedAt: null, createdAt: '2026-12-01T10:00:00Z',
  completedBy: null, completedAt: null, cancelledBy: null, cancelledAt: null, cancelReason: null,
  updatedAt: '2026-12-01T10:00:00Z',
  allowedActions: ['SALE_CREATE', 'SALE_UPDATE', 'SALE_CONFIRM', 'SALE_CANCEL'],
}

before(async () => {
  dom = new JSDOM('<!doctype html><html><body></body></html>', { url: 'http://localhost:5173/sales' })
  for (const name of ['window', 'document', 'HTMLElement']) {
    Object.defineProperty(globalThis, name, { configurable: true, value: dom.window[name] })
  }
  globalThis.IS_REACT_ACT_ENVIRONMENT = true
  ;({ createRoot } = await import('react-dom/client'))
  globalThis.fetch = async () => { throw new Error('Real network is forbidden') }
  dom.window.HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', '') }
  dom.window.HTMLDialogElement.prototype.close = function () { this.removeAttribute('open') }
  server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom' })
  SalesPage = (await server.ssrLoadModule('/src/features/sales/SalesPage.jsx')).SalesPage
})

beforeEach(() => {
  calls = []
  client = {
    async list(query) {
      calls.push(['list', query])
      return { items: [], page: query.page, size: 20, totalElements: 0, totalPages: 0,
        allowedActions: draft.allowedActions }
    },
    async detail() { return draft },
    async create(values) { calls.push(['create', values]); return draft },
    async addItem(id, values) {
      calls.push(['addItem', id, values])
      return { ...draft, items: [{ id: '12', productId: product.id, sku: product.sku,
        productName: product.name, quantity: values.quantity, unitPrice: '125',
        lineTotal: String(Number(values.quantity) * 125) }], totalAmount: '250' }
    },
    async confirm(id) {
      calls.push(['confirm', id])
      return { ...draft, status: 'CONFIRMED', totalAmount: '250' }
    },
    async cancel(id, reason) {
      calls.push(['cancel', id, reason])
      return { ...draft, status: 'CANCELLED', cancelReason: reason }
    },
    async complete(id) {
      calls.push(['complete', id])
      return { ...draft, status: 'COMPLETED' }
    },
  }
  container = document.body.appendChild(document.createElement('div'))
  root = createRoot(container)
})

test('Sales Staff cancels a draft with a required reason', async () => {
  client.list = async query => ({ items: [draft], page: query.page, size: 20, totalElements: 1,
    totalPages: 1, allowedActions: ['SALE_CANCEL'] })
  client.detail = async () => draft
  await render(['SALE_READ', 'SALE_CANCEL'])
  await click(button('Chi tiết'))
  await click(button('Hủy đơn bán'))
  await change(container.querySelector('dialog textarea'), 'customer changed mind')
  await submit()
  assert.deepEqual(calls.find(([kind]) => kind === 'cancel'), ['cancel', draft.id, 'customer changed mind'])
  assert.match(container.querySelector('[role="status"]').textContent, /Đã hủy đơn bán/)
})

afterEach(async () => { await act(async () => root.unmount()); container.remove() })
after(async () => { await server.close(); dom.window.close() })

const button = label => [...container.querySelectorAll('button')].find(item => item.textContent.includes(label))
async function click(element) {
  assert.ok(element)
  await act(async () => { element.click(); await new Promise(resolve => setTimeout(resolve, 0)) })
}
async function change(element, value) {
  assert.ok(element)
  await act(async () => {
    Object.getOwnPropertyDescriptor(Object.getPrototypeOf(element), 'value').set.call(element, value)
    element.dispatchEvent(new window.Event(element.tagName === 'SELECT' ? 'change' : 'input', { bubbles: true }))
  })
}
async function submit() {
  await act(async () => container.querySelector('dialog form').dispatchEvent(
    new window.Event('submit', { bubbles: true, cancelable: true })))
}
async function render(permissions) {
  await act(async () => root.render(createElement(SalesPage, {
    permissions,
    client,
    customersApi: { async list() { return { items: [customer] } } },
    productsApi: { async list() { return { items: [product] } } },
  })))
}

test('Sales Staff creates a walk-in draft, adds a product, and confirms stock-out', async () => {
  await render(['SALE_READ', 'SALE_CREATE', 'SALE_UPDATE', 'SALE_CONFIRM'])
  await click(button('Tạo đơn bán'))
  await submit()
  assert.deepEqual(calls.find(([kind]) => kind === 'create'), [
    'create', { customerId: null, notes: null },
  ])
  await click(button('Thêm dòng hàng'))
  await change(container.querySelector('dialog select'), product.id)
  await change(container.querySelector('dialog input[name="quantity"]'), '2')
  await submit()
  assert.deepEqual(calls.find(([kind]) => kind === 'addItem'), [
    'addItem', draft.id, { productId: product.id, quantity: '2' },
  ])
  await click(button('Xác nhận bán và xuất kho'))
  assert.ok(calls.some(([kind, id]) => kind === 'confirm' && id === draft.id))
  assert.match(container.querySelector('[role="status"]').textContent, /Đã xác nhận đơn bán/)
})
