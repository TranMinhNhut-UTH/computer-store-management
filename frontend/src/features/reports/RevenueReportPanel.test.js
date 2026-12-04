import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { act, createElement } from 'react'

let dom, server, Panel, createRoot
const formData = globalThis.FormData
before(async () => {
  dom = new JSDOM('<body></body>', { url: 'http://localhost' })
  globalThis.window = dom.window
  globalThis.document = dom.window.document
  globalThis.FormData = dom.window.FormData
  globalThis.IS_REACT_ACT_ENVIRONMENT = true
  ;({ createRoot } = await import('react-dom/client'))
  server = await createServer({ server: { middlewareMode: true, hmr: false, ws: false }, appType: 'custom' })
  Panel = (await server.ssrLoadModule('/src/features/reports/RevenueReportPanel.jsx')).RevenueReportPanel
})
after(async () => {
  if (server) await server.close()
  dom?.window.close()
  globalThis.FormData = formData
})
test('date filter validates, shows loading, renders exact empty totals and retries errors', async () => {
  const container = document.body.appendChild(document.createElement('div'))
  const root = createRoot(container)
  let resolve, call = 0
  const client = { getRevenue(query) {
    assert.deepEqual(query, { fromDate: '2026-12-01', toDate: '2026-12-02', page: 0 })
    if (++call === 1) return new Promise(complete => { resolve = complete })
    return Promise.reject({ status: 403 })
  } }
  try {
    await act(async () => root.render(createElement(Panel, { client })))
    const form = container.querySelector('form')
    const submit = () => form.dispatchEvent(new window.Event('submit', { bubbles: true, cancelable: true }))
    form.elements.fromDate.value = '2026-12-03'
    form.elements.toDate.value = '2026-12-02'
    await act(async () => submit())
    assert.match(container.textContent, /Chọn khoảng ngày hợp lệ/)
    assert.equal(call, 0)
    form.elements.fromDate.value = '2026-12-01'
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
