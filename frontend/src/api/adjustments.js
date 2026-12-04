import { ApiError, createApiTransport, validateListPage } from './client.js'
import { createAuthClient } from './auth.js'

const base = '/api/v1/adjustments'
const id = value => typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value)
const delta = value => typeof value === 'string' && /^-?(0|[1-9][0-9]{0,18})$/.test(value)

function record(value) {
  if (!value || !id(value.id) || !Array.isArray(value.items)
      || !value.items.every(item => id(item.id) && id(item.productId) && delta(item.quantityDelta))) throw new ApiError(502)
  return value
}

export function createAdjustmentClient(fetchRequest = globalThis.fetch.bind(globalThis)) {
  const request = createApiTransport(fetchRequest)
  const auth = createAuthClient(fetchRequest)
  async function write(path, body) {
    const csrf = await auth.refreshCsrf()
    return record(await request(path, { method: 'POST', headers: { [csrf.headerName]: csrf.token,
      ...(body ? { 'Content-Type': 'application/json' } : {}) }, ...(body ? { body: JSON.stringify(body) } : {}) }))
  }
  return {
    async list({ page = 0, size = 20 } = {}, options) {
      const data = await request(`${base}?${new URLSearchParams({ page: String(page), size: String(size) })}`, options)
      validateListPage(data, page, size)
      return data
    },
    async detail(selectedId, options) {
      if (!id(selectedId)) throw new ApiError(400)
      return record(await request(`${base}/${selectedId}`, options))
    },
    propose(stocktakeId, values) {
      if (!id(stocktakeId)) throw new ApiError(400)
      return write(`${base}/from-stocktakes/${stocktakeId}`, values)
    },
    approve(selectedId) {
      if (!id(selectedId)) throw new ApiError(400)
      return write(`${base}/${selectedId}/approve`)
    },
    reject(selectedId, values) {
      if (!id(selectedId)) throw new ApiError(400)
      return write(`${base}/${selectedId}/reject`, values)
    },
    cancel(selectedId, values) {
      if (!id(selectedId)) throw new ApiError(400)
      return write(`${base}/${selectedId}/cancel`, values)
    },
  }
}

export const adjustmentClient = createAdjustmentClient()
