import { ApiError, createApiTransport, validateListPage } from './client.js'
import { createAuthClient } from './auth.js'

const base = '/api/v1/stocktakes'
const request = createApiTransport()
const auth = createAuthClient()
const id = value => typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value)
const integer = value => typeof value === 'string' && /^(0|[1-9][0-9]{0,18})$/.test(value)

function detail(value) {
  if (!value || !id(value.id) || !Array.isArray(value.items)
      || !value.items.every(row => id(row.id) && id(row.productId) && integer(row.systemQuantity)
        && (row.countedQuantity === null || integer(row.countedQuantity))
        && (row.variance === null || /^-?(0|[1-9][0-9]*)$/.test(row.variance)))) throw new ApiError(502)
  return value
}

export function createStocktakeClient(fetchRequest = globalThis.fetch.bind(globalThis)) {
  const call = createApiTransport(fetchRequest)
  const csrf = createAuthClient(fetchRequest)
  async function write(path, body) {
    const token = await csrf.refreshCsrf()
    return detail(await call(path, { method: 'POST', headers: { [token.headerName]: token.token,
      ...(body ? { 'Content-Type': 'application/json' } : {}) }, ...(body ? { body: JSON.stringify(body) } : {}) }))
  }
  return {
    async list({ page = 0, size = 20 } = {}, options) {
      const data = await call(`${base}?${new URLSearchParams({ page: String(page), size: String(size) })}`, options)
      validateListPage(data, page, size)
      return data
    },
    async detail(selectedId, options) {
      if (!id(selectedId)) throw new ApiError(400)
      return detail(await call(`${base}/${selectedId}`, options))
    },
    start(values) { return write(base, values) },
    count(stocktakeId, productId, countedQuantity) {
      if (!id(stocktakeId) || !id(productId) || !integer(countedQuantity)) throw new ApiError(400)
      return write(`${base}/${stocktakeId}/items/${productId}/count`, { countedQuantity })
    },
  }
}

export const stocktakeClient = createStocktakeClient()
