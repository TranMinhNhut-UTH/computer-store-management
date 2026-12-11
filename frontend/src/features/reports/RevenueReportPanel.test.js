import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { act, createElement } from 'react'

let dom, server, Panel, createRoot, revenueDates
const formData = globalThis.FormData
before(async () => {
  dom = new JSDOM('<body></body>', { url: 'http://localhost' })
  globalThis.window = dom.window
  globalThis.document = dom.window.document
  globalThis.FormData = dom.window.FormData
  globalThis.IS_REACT_ACT_ENVIRONMENT = true
  ;({ createRoot } = await import('react-dom/client'))
  server = await createServer({ server: { middlewareMode: true, hmr: false, ws: false }, appType: 'custom' })
  ;({ RevenueReportPanel: Panel, revenueDates } = await server.ssrLoadModule('/src/features/reports/RevenueReportPanel.jsx'))
})
after(async () => {
  if (server) await server.close()
  dom?.window.close()
  globalThis.FormData = formData
})

test('presets use Vietnam day boundaries with inclusive seven-day dates', () => {
  const now = new Date('2026-12-10T18:00:00Z')
  assert.deepEqual(revenueDates('today', now), { fromDate: '2026-12-11', toDate: '2026-12-11' })
  assert.deepEqual(revenueDates('week', now), { fromDate: '2026-12-05', toDate: '2026-12-11' })
  assert.deepEqual(revenueDates('month', now), { fromDate: '2026-12-01', toDate: '2026-12-11' })
  assert.deepEqual(revenueDates('week', new Date('2026-01-01T00:00:00Z')), { fromDate: '2025-12-26', toDate: '2026-01-01' })
})

test('today loads automatically; presets reset pagination and negative net values remain exact', async () => {
  const container = document.body.appendChild(document.createElement('div'))
  const root = createRoot(container)
  const queries = []
  const client = { async getRevenue(query) {
    queries.push(query)
    return { summary: { grossRevenue:'100', returnValue:'250', netRevenue:'-150', quantitySold:'1', quantityReturned:'2', netQuantity:'-1' },
      items: [{ productId:'1', sku:'P019', productName:'Màn hình', quantitySold:'1', quantityReturned:'2', netQuantity:'-1' }],
      page:query.page, size:20, totalPages:2, totalElements:21 }
  } }
  try {
    const before = revenueDates('today')
    await act(async () => root.render(createElement(Panel, { client })))
    assert.deepEqual(queries[0], { ...before, page:0 })
    assert.equal(container.querySelectorAll('.revenue-kpis > div').length, 6)
    assert.match(container.querySelector('.revenue-kpis').textContent, /-150/)
    assert.match(container.querySelector('tbody').textContent, /P019Màn hình12-1/)
    await act(async () => [...container.querySelectorAll('button')].find(node => node.textContent === 'Trang sau').click())
    assert.equal(queries.at(-1).page, 1)
    const select = container.querySelector('select')
    for (const preset of ['week', 'month']) {
      await act(async () => { select.value = preset; select.dispatchEvent(new window.Event('change', { bubbles:true })) })
      assert.deepEqual(queries.at(-1), { ...revenueDates(preset), page:0 })
    }
    const count = queries.length
    await act(async () => { select.value = 'custom'; select.dispatchEvent(new window.Event('change', { bubbles:true })) })
    assert.equal(queries.length, count)
  } finally { await act(async () => root.unmount()); container.remove() }
})
test('date filter validates, shows loading, renders exact empty totals and retries errors', async () => {
  const container = document.body.appendChild(document.createElement('div'))
  const root = createRoot(container)
  let resolve, call = 0
  const client = { getRevenue(query) {
    if (query.fromDate !== '2026-12-01' || query.toDate !== '2026-12-02') return Promise.resolve({ summary: { grossRevenue:'0', returnValue:'0', netRevenue:'0', quantitySold:'0', quantityReturned:'0', netQuantity:'0' }, items:[], page:0, totalPages:0, totalElements:0 })
    if (++call === 1) return new Promise(complete => { resolve = complete })
    return Promise.reject({ status: 403 })
  } }
  try {
    await act(async () => root.render(createElement(Panel, { client })))
    const form = container.querySelector('form')
    const submit = () => form.dispatchEvent(new window.Event('submit', { bubbles: true, cancelable: true }))
    const fill = async (name, value) => act(async () => {
      Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set.call(form.elements[name], value)
      form.elements[name].dispatchEvent(new window.Event('input', { bubbles: true }))
    })
    await fill('fromDate', '2026-12-03')
    await fill('toDate', '2026-12-02')
    await act(async () => submit())
    assert.match(container.textContent, /Chọn khoảng ngày hợp lệ/)
    assert.equal(call, 0)
    await fill('fromDate', '2026-12-01')
    await act(async () => submit())
    assert.match(container.textContent, /Đang tải doanh thu/)
    await act(async () => resolve({ summary: { grossRevenue: '9007199254740993', returnValue: '0',
      netRevenue: '9007199254740993', quantitySold: '0', quantityReturned: '0', netQuantity: '0' },
    items: [], totalPages: 0, totalElements: 0, page: 0 }))
    assert.match(container.textContent, /9\.007\.199\.254\.740\.993/)
    assert.match(container.textContent, /Không có sản phẩm/)
    await act(async () => submit())
    assert.match(container.textContent, /Bạn không có quyền/)
  } finally {
    await act(async () => root.unmount())
    container.remove()
  }
})
