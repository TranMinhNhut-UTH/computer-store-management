import assert from 'node:assert/strict'
import { before, after, beforeEach, afterEach, test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { createElement, act } from 'react'
let dom, server, root, container, createRoot, Directory, RefundPanel, CustomerPage, Sidebar
before(async () => {
  dom = new JSDOM('<html><body></body></html>', { url: 'http://localhost:5173/authorization' })
  for (const name of ['window', 'document', 'HTMLElement']) Object.defineProperty(globalThis, name, { configurable: true, value: dom.window[name] })
  globalThis.IS_REACT_ACT_ENVIRONMENT = true
  globalThis.fetch = async () => { throw new Error('Live HTTP forbidden in UI fixtures') }
  dom.window.HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', '') }
  dom.window.HTMLDialogElement.prototype.close = function () { this.removeAttribute('open') }
  ;({ createRoot } = await import('react-dom/client'))
  server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom' })
  Directory = (await server.ssrLoadModule('/src/features/authorization/PermissionDirectoryPage.jsx')).PermissionDirectoryPage
  RefundPanel = (await server.ssrLoadModule('/src/features/payments/RefundPanel.jsx')).RefundPanel
  Sidebar = (await server.ssrLoadModule('/src/components/layout/Sidebar.jsx')).Sidebar
  CustomerPage = (await server.ssrLoadModule('/src/features/customers/CustomerPage.jsx')).CustomerPage
})
beforeEach(() => { container = document.body.appendChild(document.createElement('div')); root = createRoot(container) })
afterEach(async () => { await act(async () => root.unmount()); container.remove() })
after(async () => { await server.close(); dom.window.close() })
const render = async (Component, props) => { await act(async () => root.render(createElement(Component, props))) }
const click = async button => { assert.ok(button); await act(async () => button.click()) }
const button = text => [...container.querySelectorAll('button')].find(x => x.textContent === text)
const empty = { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }

test('Role matrix denies incomplete/non-Admin capabilities without requests', async () => {
  let calls = 0; const client = { async read() { calls++; return {} } }
  for (const permissions of [[], ['CUSTOMER_DEACTIVATE', 'REFUND_READ'], ['ROLE_READ']]) {
    await render(Directory, { permissions, client }); assert.match(container.textContent, /không có quyền/)
  }
  assert.equal(calls, 0)
})
test('Admin matrix shows Vietnamese functions and actual grants with no editing controls', async () => {
  const client = { async read() { return { roles: [{ code: 'ADMIN', name: 'Quản trị', permissions: ['ROLE_READ'] }, { code: 'MANAGER', name: 'Quản lý', permissions: [] }], items: [
    { code: 'ROLE_READ', policyStatus: 'APPROVED', registered: true, grantedRoles: ['ADMIN'] },
    { code: 'PAYMENT_VOID', policyStatus: 'DENIED', registered: false, grantedRoles: [] }], uncataloguedCodes: [] } } }
  await render(Directory, { permissions: ['ROLE_READ', 'PERMISSION_READ'], client })
  assert.match(container.textContent, /Xem vai trò/i); assert.match(container.textContent, /Không cấp trong V1/)
  assert.equal(container.querySelector('[aria-label="ROLE_READ ADMIN"]').textContent, 'Có grant')
  assert.equal(container.querySelector('[aria-label="ROLE_READ MANAGER"]').textContent, '—')
  assert.equal(container.querySelectorAll('input,select,textarea,form').length, 0)
})
test('Customer deactivation requires explicit confirmation and hides inactive row actions', async () => {
  let active = true; const calls = []
  const row = { id: '4', code: 'CUS-UAT', fullName: 'Khách giả lập', active, createdAt: '2026-12-01T00:00:00Z', updatedAt: '2026-12-07T00:00:00Z' }
  const client = { async list() { return { ...empty, items: [{ ...row, active }], totalElements: 1, totalPages: 1, allowedActions: ['CUSTOMER_DEACTIVATE'] } }, async detail() { return { ...row, contact: { notes: 'Keep' } } }, async deactivate(id) { calls.push(id); active = false } }
  await render(CustomerPage, { client }); await click(container.querySelector('[aria-label="Ngừng sử dụng CUS-UAT"]'))
  assert.equal(calls.length, 0); assert.match(container.querySelector('dialog').textContent, /lịch sử giao dịch được bảo toàn/)
  await click(button('Xác nhận ngừng sử dụng')); assert.deepEqual(calls, ['4'])
  assert.equal(container.querySelector('[aria-label="Ngừng sử dụng CUS-UAT"]'), null)
})
test('Refund panel performs no fetch without REFUND_READ', async () => {
  let calls = 0
  await render(RefundPanel, { orderId: '1', permissions: ['PAYMENT_READ'], client: { async history() { calls++ } } })
  assert.equal(calls, 0); assert.equal(container.textContent, '')
})
test('Refund panel keeps exact integer strings and passes nested document scope', async () => {
  const calls = []; const client = { async history(...args) { calls.push(args); return { ...empty, totalElements: 1, totalPages: 1, items: [{ refundNo: 'RF-1', orderNo: 'SO-1', paymentNo: 'PM-1', returnNo: 'RT-7', amount: '9007199254740993', method: 'CASH', refundedAt: '2026-12-07T00:00:00Z' }] } } }
  await render(RefundPanel, { orderId: '1', returnId: '7', permissions: ['REFUND_READ'], client })
  assert.equal(calls[0][0], '1'); assert.equal(calls[0][1], '7')
  assert.match(container.textContent, /9\.007\.199\.254\.740\.993/); assert.match(container.textContent, /RF-1/)
  assert.equal(container.querySelectorAll('form,input').length, 0)
})
test('Refund denial does not show cached cross-document results', async () => {
  const client = { async history() { throw { status: 403 } } }
  await render(RefundPanel, { orderId: '2', permissions: ['REFUND_READ'], client })
  assert.match(container.textContent, /Không có quyền xem/); assert.equal(container.querySelector('table'), null)
})

test('Directory navigation follows advertised capabilities for all four roles', async () => {
  for (const [role, permissions] of [['ADMIN', ['ROLE_READ', 'PERMISSION_READ']], ['MANAGER', ['REFUND_READ']], ['SALES_STAFF', ['REFUND_READ']], ['WAREHOUSE_STAFF', ['INVENTORY_READ']]]) {
    await render(Sidebar, { permissions, selectedId: 'overview', collapsed: true, onSelect() {} })
    const link = container.querySelector('a[href="/authorization"]')
    assert.equal(Boolean(link), role === 'ADMIN')
    if (link) assert.ok(link.querySelector('path').getAttribute('d'))
  }
})
