import assert from 'node:assert/strict'
import { after, afterEach, before, beforeEach, test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { act, createElement } from 'react'

let dom, server, createRoot, root, container, SalesPage, calls, client
const customer = { id: '4', code: 'CUS-4', fullName: 'Customer Four' }
const product = { id: '9', sku: 'SKU-9', name: 'Product Nine', sellingPrice:'125' }
const completed = {
  ...draftPlaceholder(),
  status: 'COMPLETED',
  items: [{
    id: '12', productId: '9', sku: 'SKU-9', productName: 'Product Nine',
    quantity: '2', unitPrice: '125', lineTotal: '250',
  }],
  totalAmount: '250',
}
const returnDraft = {
  id: '21', returnNo: 'RT-ABC123', orderId: completed.id, orderNo: completed.orderNo,
  status: 'DRAFT', reason: 'Unopened item', items: [], totalRefundAmount: '0',
  createdBy: 'sales', confirmedBy: null, confirmedAt: null, cancelledBy: null, cancelledAt: null,
  cancelReason: null, createdAt: '2026-12-01T10:00:00Z', updatedAt: '2026-12-01T10:00:00Z',
  allowedActions: ['RETURN_UPDATE', 'RETURN_CANCEL'],
}
const returnLine = {
  id: '22', salesOrderItemId: '12', productId: '9', sku: 'SKU-9',
  productName: 'Product Nine', soldQuantity: '2', previouslyReturnedQuantity: '0',
  quantity: '1', restockQuantity: '1', unitRefundAmount: '125', lineRefundAmount: '125',
}
const draft = {
  id: '9007199254740993', orderNo: 'SAL-ABC123', status: 'DRAFT', customerId: null,
  customerName: null, notes: null, items: [], totalAmount: '0', createdBy: 'sales',
  confirmedBy: null, confirmedAt: null, createdAt: '2026-12-01T10:00:00Z',
  completedBy: null, completedAt: null, cancelledBy: null, cancelledAt: null, cancelReason: null,
  updatedAt: '2026-12-01T10:00:00Z',
  allowedActions: ['SALE_CREATE', 'SALE_UPDATE', 'SALE_CONFIRM', 'SALE_CANCEL'],
}

function draftPlaceholder() {
  return {
    id: '9007199254740993', orderNo: 'SAL-ABC123', status: 'DRAFT', customerId: null,
    customerName: null, notes: null, items: [], totalAmount: '0', createdBy: 'sales',
    confirmedBy: null, confirmedAt: null, createdAt: '2026-12-01T10:00:00Z',
    completedBy: null, completedAt: '2026-12-01T10:00:00Z', cancelledBy: null,
    cancelledAt: null, cancelReason: null, updatedAt: '2026-12-01T10:00:00Z',
    allowedActions: ['SALE_READ'],
  }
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
  await change(container.querySelector('.sales-workspace textarea'), 'customer changed mind')
  await submit()
  assert.deepEqual(calls.find(([kind]) => kind === 'cancel'), ['cancel', draft.id, 'customer changed mind'])
  assert.match(container.querySelector('[role="status"]').textContent, /Đã hủy đơn bán/)
})

afterEach(async () => { await act(async () => root.unmount()); container.remove() })
after(async () => { await server.close(); dom.window.close() })

const button = label => [...container.querySelectorAll('button')].find(item => !item.closest('[hidden]') && item.textContent.includes(label))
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
  await act(async () => container.querySelector('.sales-workspace form').dispatchEvent(
    new window.Event('submit', { bubbles: true, cancelable: true })))
}
async function render(permissions, returnsApi, paymentsApi, products = [product], inboxRequest) {
  await act(async () => root.render(createElement(SalesPage, {
    permissions,
    client,
    returnsApi,
    inboxRequest,
    paymentsApi,
    customersApi: { async list() { return { items: [customer] } } },
    productsApi: { async list() { return { items: products } } },
  })))
}

test('Manager collects on a Sales-owned order, retries the same intent, and refreshes after Complete', async () => {
  let state = { ...completed, status: 'CONFIRMED', allowedActions: ['SALE_COMPLETE'] }
  client.list = async query => ({ items: [state], page: query.page, size: 20, totalElements: 1, totalPages: 1, allowedActions: [] })
  client.detail = async () => state
  client.complete = async () => (state = { ...state, status: 'COMPLETED', allowedActions: [] })
  let paid = 0n, reads = 0
  const writes = []
  const paymentsApi = {
    async history(id) {
      assert.equal(id, completed.id); reads++
      return { orderId: id, orderStatus: state.status, orderTotal: '250', paidAmount: String(paid),
        outstandingAmount: String(250n - paid), items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }
    },
    async record(id, intent) {
      writes.push(intent)
      if (writes.length === 1) throw new Error('response lost')
      paid += BigInt(intent.amount)
    },
  }
  await render(['SALE_READ', 'SALE_COMPLETE', 'PAYMENT_READ', 'PAYMENT_CREATE'], undefined, paymentsApi)
  await click(button('Chi tiết'))
  await change(container.querySelector('input[inputmode=numeric]'), '100')
  await submit()
  await submit()
  assert.deepEqual(writes[0], writes[1])
  const before = reads
  await click(button('Ghi nhận bàn giao'))
  assert.ok(reads > before)
  assert.match(container.textContent, /Đã thu ròng/)
  await change(container.querySelector('input[inputmode=numeric]'), '150')
  await submit()
  assert.equal(paid, 250n)
  assert.equal(container.querySelector('.sales-workspace form'), null)
})

test('general payment capabilities do not expose a form after server document-scope denial', async () => {
  client.list = async query => ({ items: [completed], page: query.page, size: 20, totalElements: 1, totalPages: 1, allowedActions: [] })
  client.detail = async () => completed
  await render(['SALE_READ', 'PAYMENT_READ', 'PAYMENT_CREATE'], undefined, {
    async history() { throw Object.assign(new Error('scope'), { status: 403 }) },
    async record() { assert.fail('must not submit') },
  })
  await click(button('Chi tiết'))
  assert.match(container.textContent, /không có quyền xem thanh toán/)
  assert.equal(container.querySelector('.sales-workspace form'), null)
})

test('Sales Staff creates a walk-in draft, adds a product, and confirms stock-out', async () => {
  await render(['SALE_READ', 'SALE_CREATE', 'SALE_UPDATE', 'SALE_CONFIRM'])
  await click(button('Tạo đơn bán'))
  await submit()
  assert.deepEqual(calls.find(([kind]) => kind === 'create'), [
    'create', { customerId: null, notes: null },
  ])
  await click(button('Thêm dòng hàng'))
  await click([...container.querySelectorAll('.csm-selector > button')].find(x=>x.textContent.includes('sản phẩm')))
  await click(container.querySelector('[role=option][aria-selected=false]:last-child'))
  await change(container.querySelector('.sales-workspace input[name="quantity"]'), '2')
  await submit()
  assert.deepEqual(calls.find(([kind]) => kind === 'addItem'), [
    'addItem', draft.id, { productId: product.id, quantity: '2' },
  ])
  await click(button('Xác nhận bán và xuất kho'))
  assert.ok(calls.some(([kind, id]) => kind === 'confirm' && id === draft.id))
  assert.match(container.querySelector('[role="status"]').textContent, /Đã xác nhận đơn bán/)
})

test('retrying a partially saved multi-line draft reuses its ID and skips committed lines', async () => {
  const second = { ...product, id: '10', sku: 'SKU-10', name: 'Product Ten', sellingPrice: '210' }
  let saved = { ...draft, items: [] }
  let failSecond = true
  client.detail = async () => saved
  client.addItem = async (id, { productId, quantity }) => {
    calls.push(['addItem', id, productId, quantity])
    if (productId === second.id && failSecond) {
      failSecond = false
      throw { status: 503 }
    }
    const entry = productId === product.id ? product : second
    const lineTotal = BigInt(entry.sellingPrice) * BigInt(quantity)
    saved = { ...saved, totalAmount: String(BigInt(saved.totalAmount) + lineTotal),
      items: [...saved.items, { id: productId, productId, quantity, sku: entry.sku,
        productName: entry.name, unitPrice: entry.sellingPrice, lineTotal: String(lineTotal) }] }
    return saved
  }
  await render(['SALE_READ', 'SALE_CREATE', 'SALE_UPDATE'], undefined, undefined, [product, second])
  await click(button('Tạo đơn bán'))
  for (const entry of [product, second]) {
    await click(container.querySelector('.sales-workspace section[aria-label] .csm-selector > button'))
    await click([...container.querySelectorAll('[role=option]')].find(node => node.textContent.includes(entry.sku)))
    assert.equal(container.querySelector('#sales-add-quantity').value, '1')
    if (entry === product) await change(container.querySelector('#sales-add-quantity'), '2')
    await click(button('Thêm sản phẩm'))
    const picker = container.querySelector('.sales-composer .csm-selector > button')
    assert.equal(document.activeElement, picker)
    assert.match(picker.textContent, /Chọn sản phẩm/)
    assert.equal(container.querySelector('#sales-add-quantity').value, '1')
  }

  assert.equal(container.querySelectorAll('.sales-item-table tbody tr').length, 2)
  assert.equal(container.querySelector('[data-draft-total]').textContent, '460 ₫')
  const quantity = container.querySelector('.sales-item-table input')
  await change(quantity, '9223372036854775808')
  await submit()
  assert.equal(calls.filter(([kind]) => kind === 'create').length, 0)
  await change(quantity, '2')
  const listsBeforeSave = calls.filter(([kind]) => kind === 'list').length
  await submit()
  assert.equal(saved.items.length, 1)
  assert.ok(calls.filter(([kind]) => kind === 'list').length > listsBeforeSave)
  await submit()
  assert.equal(calls.filter(([kind]) => kind === 'create').length, 1)
  assert.deepEqual(calls.filter(([kind]) => kind === 'addItem'), [
    ['addItem', draft.id, product.id, '2'], ['addItem', draft.id, second.id, '1'], ['addItem', draft.id, second.id, '1'],
  ])
  assert.deepEqual(saved.items.map(item => item.sku), [product.sku, second.sku])
  assert.equal(saved.totalAmount, '460')
  assert.equal(container.querySelector('.sales-order-total strong').textContent, '460 ₫')
  assert.equal(container.querySelector('.sales-workflow [aria-current=step]').textContent, '1Đơn nháp')
})

test('multi-line Return save resumes after partial failure without duplicate draft or line', async () => {
  const second = { ...completed.items[0], id: '13', productId: '10', sku: 'SKU-10' }
  const order = { ...completed, items: [...completed.items, second] }
  client.list = async query => ({ items: [order], page: query.page, size: 20, totalElements: 1, totalPages: 1, allowedActions: [] })
  client.detail = async () => order
  let saved = { ...returnDraft, items: [] }, creates = 0, fail = true
  const writes = []
  const returnsApi = {
    async list() { return [] },
    async create() { creates++; return saved },
    async detail() { return saved },
    async addItem(orderId, id, values) {
      writes.push(values.salesOrderItemId)
      if (values.salesOrderItemId === '13' && fail) { fail = false; throw { status: 503 } }
      saved = { ...saved, items: [...saved.items, { ...returnLine, ...values, id: values.salesOrderItemId }], totalRefundAmount: String((saved.items.length + 1) * 125) }
      return saved
    },
  }
  await render(['SALE_READ', 'RETURN_READ', 'RETURN_CREATE', 'RETURN_UPDATE'], returnsApi)
  await click(button('Chi tiết'))
  await click(button('Phiếu trả hàng'))
  await click(button('Tạo phiếu trả hàng'))
  await change(container.querySelector('.sales-workspace textarea'), 'Unopened item')
  for (const sku of ['SKU-9', 'SKU-10']) await click(container.querySelector('input[aria-label="Chọn ' + sku + '"]'))
  assert.match(container.textContent, /250 ₫/)
  await submit()
  assert.equal(saved.items.length, 1)
  await click(button('Quay lại'))
  assert.equal(button('Tạo phiếu trả hàng').disabled, true)
  await click(button('Tiếp tục lưu phiếu nháp'))
  await submit()
  assert.equal(creates, 1)
  assert.deepEqual(writes, ['12', '13', '13'])
  assert.equal(saved.items.length, 2)
  assert.equal(button('Xác nhận trả hàng'), undefined)
})

test('Manager can confirm a Return only when the server advertises the action', async () => {
  const returnCalls = []
  let paymentReads = 0
  client.list = async query => ({ items: [completed], page: query.page, size: 20,
    totalElements: 1, totalPages: 1, allowedActions: [] })
  client.detail = async () => completed
  const returnsApi = {
    async list() { return [{ ...returnDraft, items: [returnLine], totalRefundAmount: '125',
      allowedActions: ['RETURN_CONFIRM'] }] },
    async confirm(orderId, returnId) {
      returnCalls.push(['confirm', orderId, returnId])
      return { ...returnDraft, status: 'CONFIRMED', allowedActions: [] }
    },
  }
  await render(['SALE_READ', 'RETURN_READ', 'RETURN_CONFIRM', 'PAYMENT_READ'], returnsApi, {
    async history() {
      paymentReads++
      return { orderId: completed.id, orderStatus: 'COMPLETED', orderTotal: '250', paidAmount: '250',
        outstandingAmount: '0', items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }
    },
  })
  await click(button('Chi tiết'))
  await click(button('Phiếu trả hàng'))
  await click(container.querySelector('.sales-returns tbody td:last-child button'))
  await click(button('Xác nhận trả hàng'))
  assert.equal(paymentReads, 2)

  assert.deepEqual(returnCalls, [['confirm', completed.id, returnDraft.id]])
  assert.ok([...container.querySelectorAll('[role="status"]')]
    .some(element => /Đã xác nhận trả hàng/.test(element.textContent)))
})

test('Return retry reconciles a committed line after its response is lost', async () => {
  client.list = async query => ({ items: [completed], page:query.page, size:20, totalElements:1, totalPages:1, allowedActions:[] })
  client.detail = async () => completed
  let saved = { ...returnDraft, items:[] }, creates = 0, writes = 0
  const returnsApi = {
    async list() { return [] },
    async create() { creates++; return saved },
    async detail() { return saved },
    async addItem() {
      writes++
      saved = { ...saved, items:[returnLine], totalRefundAmount:'125' }
      throw new Error('committed response lost')
    },
  }
  await render(['SALE_READ','RETURN_READ','RETURN_CREATE','RETURN_UPDATE','RETURN_CONFIRM'], returnsApi)
  await click(button('Chi tiết'))
  await click(button('Phiếu trả hàng'))
  await click(button('Tạo phiếu trả hàng'))
  await change(container.querySelector('.sales-returns textarea'), 'Unopened item')
  await click(container.querySelector('input[aria-label="Chọn SKU-9"]'))
  await submit()
  await submit()
  assert.equal(creates, 1)
  assert.equal(writes, 1)
  assert.equal(saved.items.length, 1)
  assert.equal(container.querySelectorAll('.sales-returns .sales-item-table tbody tr').length, 1)
  // A general grant cannot override the document's allowedActions.
  assert.equal(button('Xác nhận trả hàng'), undefined)
})

test('uncertain Return creation blocks retries and restock validation prevents writes', async () => {
  client.list = async query => ({ items: [completed], page: query.page, size: 20, totalElements: 1, totalPages: 1, allowedActions: [] })
  client.detail = async () => completed
  let creates = 0, lists = 0
  const returnsApi = {
    async list() { lists++; return [] },
    async create() { creates++; throw new Error('response lost') },
    async addItem() { assert.fail('must not write items without a known draft') },
  }
  await render(['SALE_READ', 'RETURN_READ', 'RETURN_CREATE', 'RETURN_UPDATE'], returnsApi)
  await click(button('Chi tiết'))
  await click(button('Phiếu trả hàng'))
  await click(button('Tạo phiếu trả hàng'))
  await change(container.querySelector('.sales-returns textarea'), 'Unopened item')
  await click(container.querySelector('input[aria-label="Chọn SKU-9"]'))
  await change(container.querySelector('input[aria-label="Nhập kho SKU-9"]'), '2')
  await submit()
  assert.equal(creates, 0)
  await change(container.querySelector('input[aria-label="Nhập kho SKU-9"]'), '1')
  await submit()
  await submit()
  assert.equal(creates, 1)
  assert.equal(button('Lưu phiếu trả hàng').disabled, true)
  await click(button('Quay lại'))
  await click(button('Tải lại phiếu để đối chiếu'))
  assert.equal(lists, 2)
  assert.equal(button('Tạo phiếu trả hàng').disabled, true)
  assert.match(container.textContent, /Kết quả tạo phiếu chưa xác định/)
})

for (const transition of ['confirm','cancel']) test('Inbox opens the exact Return without mutations and refreshes after ' + transition, async () => {
  let saved={...returnDraft,reason:'Target Return',items:[returnLine],totalRefundAmount:'125',allowedActions:['RETURN_CONFIRM','RETURN_CANCEL']}
  let mutations=0,reads=0
  const returnsApi={
    async list(){return [{...saved,id:'99',reason:'Another Return'},saved]},
    async detail(orderId,returnId){assert.equal(orderId,completed.id);assert.equal(returnId,saved.id);return saved},
    async [transition](orderId,returnId){assert.equal(orderId,completed.id);assert.equal(returnId,saved.id);mutations++;saved={...saved,status:transition==='confirm'?'CONFIRMED':'CANCELLED',allowedActions:[]};return saved},
  }
  client.detail=async id=>{assert.equal(id,completed.id);return completed}
  const inboxRequest=async url=>{
    reads++;const q=new URL(url,'http://localhost').searchParams;const pending=saved.status==='DRAFT'
    return {items:pending?[{id:saved.id,returnNo:saved.returnNo,orderId:completed.id,orderNo:completed.orderNo,status:saved.status,createdBy:'sales',createdAt:saved.createdAt}]:[],page:Number(q.get('page')),size:Number(q.get('size')),totalElements:pending?1:0,totalPages:pending?1:0}
  }
  await render(['SALE_READ','RETURN_READ','RETURN_CONFIRM','RETURN_CANCEL'],returnsApi,undefined,[product],inboxRequest)
  await click(container.querySelector('.return-inbox-toggle'))
  await click([...container.querySelectorAll('.return-inbox button')].find(node=>node.textContent==='Mở đơn'))
  assert.match(container.querySelector('.sales-returns .sales-order-grid').textContent,/Target Return/)
  assert.equal(mutations,0)
  assert.equal(container.querySelectorAll('.sales-returns table tbody tr').length,1)
  if(transition==='confirm') await click(button('Xác nhận trả hàng'))
  else {
    await click(button('Hủy phiếu nháp'))
    await change(container.querySelector('.sales-returns textarea'),'Không cần trả nữa')
    await submit()
  }
  assert.equal(mutations,1)
  assert.ok(reads>=2)
  await click(button('Về danh sách đơn'))
  assert.equal(container.querySelector('.return-inbox-count').textContent,'0')
  assert.match(container.querySelector('.return-inbox').textContent,/Không có phiếu trả hàng chờ xác nhận/)
})
