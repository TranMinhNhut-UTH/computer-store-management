import assert from 'node:assert/strict'
import { after, afterEach, before, beforeEach, test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { act, createElement } from 'react'

let dom, server, createRoot, root, container, PurchasePage, calls, client
const supplier = { id: '4', code: 'SUP-4', name: 'Supplier Four' }
const product = { id: '9', sku: 'SKU-9', name: 'Product Nine' }
const draft = {
  id: '9007199254740993', documentNo: 'PUR-ABC123', status: 'DRAFT', supplierId: supplier.id,
  supplierName: supplier.name, notes: null, items: [], totalAmount: '0', createdBy: 'warehouse',
  confirmedBy: null, cancelledBy: null, confirmedAt: null, cancelledAt: null,
  createdAt: '2026-12-01T10:00:00Z', updatedAt: '2026-12-01T10:00:00Z',
  allowedActions: ['PURCHASE_CREATE', 'PURCHASE_UPDATE', 'PURCHASE_CONFIRM', 'PURCHASE_CANCEL'],
}

before(async () => {
  dom = new JSDOM('<!doctype html><html><body></body></html>', { url: 'http://localhost:5173/purchases' })
  for (const name of ['window', 'document', 'HTMLElement']) {
    Object.defineProperty(globalThis, name, { configurable: true, value: dom.window[name] })
  }
  globalThis.IS_REACT_ACT_ENVIRONMENT = true
  ;({ createRoot } = await import('react-dom/client'))
  globalThis.fetch = async () => { throw new Error('Real network is forbidden') }
  dom.window.HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', '') }
  dom.window.HTMLDialogElement.prototype.close = function () { this.removeAttribute('open') }
  server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom' })
  PurchasePage = (await server.ssrLoadModule('/src/features/purchases/PurchasePage.jsx')).PurchasePage
})

beforeEach(() => {
  calls = []
  client = {
    async list(query) {
      calls.push(['list', query])
      return { items: [], page: query.page, size: 20, totalElements: 0, totalPages: 0,
        allowedActions: draft.allowedActions }
    },
    async detail(id) { calls.push(['detail', id]); return draft },
    async create(values) { calls.push(['create', values]); return draft },
    async update(id, values) { calls.push(['update', id, values]); return { ...draft, notes: values.notes } },
    async addItem(id, values) {
      calls.push(['addItem', id, values])
      return { ...draft, items: [{ id: '12', productId: product.id, sku: product.sku,
        productName: product.name, quantity: values.quantity, unitCost: values.unitCost,
        lineTotal: String(Number(values.quantity) * Number(values.unitCost)) }], totalAmount: '300' }
    },
    async confirm(id) { calls.push(['confirm', id]); return { ...draft, status: 'CONFIRMED', items: draft.items } },
  }
  container = document.body.appendChild(document.createElement('div'))
  root = createRoot(container)
})

afterEach(async () => { await act(async () => root.unmount()); container.remove() })
after(async () => { await server.close(); dom.window.close() })

const button = label => [...container.querySelectorAll('button')].find(item => item.textContent.includes(label))
async function click(element) {
  assert.ok(element)
  await act(async () => { element.click(); await new Promise(resolve => setTimeout(resolve, 0)) })
}
async function change(selector, value) {
  const element = container.querySelector(selector)
  assert.ok(element)
  await act(async () => {
    Object.getOwnPropertyDescriptor(Object.getPrototypeOf(element), 'value').set.call(element, value)
    element.dispatchEvent(new window.Event(element.tagName === 'SELECT' ? 'change' : 'input', { bubbles: true }))
  })
}

test('purchase date filters interpret wall time in Vietnam and send UTC', async () => {
  await render(['PURCHASE_READ'])
  await change('input[name=from]', '2026-12-01T00:00')
  await change('input[name=to]', '2026-12-02T00:00')
  const request = calls.filter(([kind]) => kind === 'list').at(-1)[1]
  assert.equal(request.from, '2026-11-30T17:00:00.000')
  assert.equal(request.to, '2026-12-01T17:00:00.000')
  assert.equal(request.page, 0)
})
async function submit() {
  await act(async () => container.querySelector('dialog form').dispatchEvent(
    new window.Event('submit', { bubbles: true, cancelable: true })))
}
async function render(permissions) {
  await act(async () => root.render(createElement(PurchasePage, {
    permissions,
    client,
    suppliersApi: { async list() { return { items: [supplier] } } },
    productsApi: { async list() { return { items: [product], totalPages: 1 } } },
  })))
}

test('Manager can read purchase list and detail but has no draft mutation actions', async () => {
  client.list = async query => ({ ...await clientList(query), items: [{
    id: draft.id, documentNo: draft.documentNo, status: draft.status,
    supplierId: supplier.id, supplierName: supplier.name, totalAmount: '0',
    createdBy: 'warehouse', createdAt: draft.createdAt, updatedAt: draft.updatedAt,
  }], totalElements: 1, totalPages: 1, allowedActions: [] })
  async function clientList(query) {
    return { items: [], page: query.page, size: 20, totalElements: 0, totalPages: 0, allowedActions: [] }
  }
  await render(['PURCHASE_READ'])
  assert.match(container.querySelector('tbody').textContent, /PUR-ABC123/)
  assert.match(container.querySelector('tbody').textContent, /0\s*₫/)
  assert.equal(button('Tạo phiếu nhập'), undefined)
  await click(button('Chi tiết'))
  assert.match(container.querySelector('dialog').textContent, /Supplier Four/)
  assert.match(container.querySelector('dialog').textContent, /0\s*₫/)
  assert.equal(button('Thêm dòng hàng'), undefined)
  assert.equal(button('Xác nhận nhập kho'), undefined)
  assert.equal(button('Hủy phiếu'), undefined)
})

test('Warehouse creates a draft, adds a line, and confirms it through server-authorized actions', async () => {
  const originalAdd = client.addItem
  client.addItem = async (id, values) => {
    const updated = await originalAdd(id, values)
    client.detail = async () => updated
    client.confirm = async purchaseId => {
      calls.push(['confirm', purchaseId])
      return { ...updated, status: 'CONFIRMED', confirmedBy: 'warehouse' }
    }
    return updated
  }
  await render(['PURCHASE_READ', 'PURCHASE_CREATE', 'PURCHASE_UPDATE', 'PURCHASE_CONFIRM'])
  await click(button('Tạo phiếu nhập'))
  await change('dialog select', supplier.id)
  await submit()
  assert.deepEqual(calls.find(([kind]) => kind === 'create'), ['create', { supplierId: supplier.id, notes: null }])
  await click(button('Thêm dòng hàng'))
  await click(container.querySelector('dialog .csm-selector > button'))
  await click(container.querySelector('dialog [role=option][data-value]'))
  await change('[name=quantity]', '3')
  await change('[name=unitCost]', '100')
  await submit()
  assert.deepEqual(calls.find(([kind]) => kind === 'addItem'), [
    'addItem', draft.id, { productId: product.id, quantity: '3', unitCost: '100' },
  ])
  assert.match(container.querySelector('dialog').textContent, /300\s*₫/)
  await click(button('Xác nhận nhập kho'))
  assert.ok(calls.some(([kind, id]) => kind === 'confirm' && id === draft.id))
  assert.match(container.querySelector('dialog').textContent, /Đã xác nhận/)
  assert.equal(button('Xác nhận nhập kho'), undefined)
})

test('Warehouse can update supplier metadata only while the purchase remains a draft', async () => {
  await render(['PURCHASE_READ', 'PURCHASE_CREATE', 'PURCHASE_UPDATE'])
  await click(button('Tạo phiếu nhập'))
  await change('dialog select', supplier.id)
  await submit()
  await click(button('Sửa thông tin phiếu'))
  await change('dialog input', 'Rush shipment')
  await submit()
  assert.deepEqual(calls.find(([kind]) => kind === 'update'), [
    'update', draft.id, { supplierId: supplier.id, notes: 'Rush shipment' },
  ])
  assert.match(container.querySelector('dialog').textContent, /Rush shipment/)
  assert.ok(button('Sửa thông tin phiếu'))
})
