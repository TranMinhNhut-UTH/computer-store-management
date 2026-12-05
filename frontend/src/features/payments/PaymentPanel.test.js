import assert from 'node:assert/strict'
import { before, after, beforeEach, afterEach, test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { act, createElement } from 'react'

let dom, server, root, container, createRoot, Panel
const orderId = '9007199254740993'
const full = ['PAYMENT_READ', 'PAYMENT_CREATE']
const history = { orderId, orderStatus: 'CONFIRMED', orderTotal: orderId, paidAmount: '0', outstandingAmount: orderId,
  items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }

before(async () => {
  dom = new JSDOM('<body></body>', { url: 'http://localhost' })
  globalThis.window = dom.window
  globalThis.document = dom.window.document
  globalThis.IS_REACT_ACT_ENVIRONMENT = true
  ;({ createRoot } = await import('react-dom/client'))
  server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom' })
  Panel = (await server.ssrLoadModule('/src/features/payments/PaymentPanel.jsx')).PaymentPanel
})
beforeEach(() => {
  window.sessionStorage.clear()
  container = document.body.appendChild(document.createElement('div'))
  root = createRoot(container)
})
afterEach(async () => { await act(async () => root.unmount()); container.remove() })
after(async () => { await server.close(); dom.window.close() })

async function render(client, permissions = full) {
  await act(async () => root.render(createElement(Panel, { orderId, client, permissions })))
}
async function fill(value) {
  const input = container.querySelector('input')
  await act(async () => {
    Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set.call(input, value)
    input.dispatchEvent(new window.Event('input', { bubbles: true }))
  })
}

test('a document-scope 403 hides collection even with a saved retry key and general grants', async () => {
  window.sessionStorage.setItem('csm:payment-request:' + orderId, '00000000-0000-4000-8000-000000000001')
  await render({ async history() { throw Object.assign(new Error('denied'), { status: 403 }) } })
  assert.match(container.querySelector('[role=alert]').textContent, /không có quyền xem/)
  assert.equal(container.querySelector('form'), null)
})
function dispatchSubmit() {
  container.querySelector('form').dispatchEvent(new window.Event('submit', { bubbles: true, cancelable: true }))
}

test('server capabilities enable collection for Manager or Sales without client ownership inference', async () => {
  let reads = 0
  const client = { async history() { reads++; return history } }
  await render(client, [])
  assert.equal(reads, 0)
  await render(client, ['PAYMENT_READ'])
  assert.match(container.textContent, /9\.007\.199\.254\.740\.993/)
  assert.equal(container.querySelector('form'), null)
  await render(client)
  await fill('9007199254740994')
  assert.ok(container.querySelector('button[type=submit]').disabled)
  await fill(orderId)
  assert.equal(container.querySelector('button[type=submit]').disabled, false)
})

test('duplicate submits are suppressed and retry reuses the same key then refreshes', async () => {
  let reads = 0, rejectWrite
  const writes = []
  const client = {
    async history() {
      reads++
      return writes.length === 2 ? { ...history, paidAmount: orderId, outstandingAmount: '0' } : history
    },
    record(id, intent) {
      assert.equal(id, orderId)
      writes.push(intent)
      return writes.length === 1 ? new Promise((resolve, reject) => { rejectWrite = reject }) : Promise.resolve({})
    },
  }
  await render(client)
  await fill(orderId)
  await act(async () => { dispatchSubmit(); dispatchSubmit() })
  assert.equal(writes.length, 1)
  await act(async () => rejectWrite(new Error('connection reset')))
  assert.match(container.textContent, /Chưa xác nhận kết quả/)
  await act(async () => dispatchSubmit())
  assert.equal(writes.length, 2)
  assert.deepEqual(writes[0], writes[1])
  assert.equal(reads, 2)
  assert.match(container.textContent, /Đã ghi nhận khoản thanh toán/)
  assert.equal(container.querySelector('form'), null)
})

test('reload preserves only the request key and lets a settled order replay it', async () => {
  const key = '00000000-0000-4000-8000-000000000001'
  window.sessionStorage.setItem('csm:payment-request:' + orderId, key)
  let received
  const client = {
    async history() { return { ...history, paidAmount: orderId, outstandingAmount: '0' } },
    async record(id, intent) { received = intent },
  }
  await render(client)
  assert.match(container.textContent, /Có khoản thu chưa xác nhận/)
  assert.equal(container.querySelector('input').value, '')
  await fill(orderId)
  await act(async () => dispatchSubmit())
  assert.deepEqual(received, { amount: orderId, method: 'CASH', requestKey: key })
  assert.equal(window.sessionStorage.length, 0)
})
