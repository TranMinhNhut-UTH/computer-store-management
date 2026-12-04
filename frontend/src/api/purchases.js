import { ApiError, createApiTransport, validateListPage } from './client.js'
import { createAuthClient } from './auth.js'

const base = '/api/v1/purchases'
const idPattern = /^[1-9][0-9]{0,18}$/
const integerPattern = /^(0|[1-9][0-9]{0,18})$/
const actions = ['PURCHASE_CREATE', 'PURCHASE_UPDATE', 'PURCHASE_CONFIRM', 'PURCHASE_CANCEL']
const states = new Set(['DRAFT', 'CONFIRMED', 'CANCELLED'])
const instant = value => typeof value === 'string' && Number.isFinite(Date.parse(value))

function path(id) {
  if (typeof id !== 'string' || !idPattern.test(id) || BigInt(id) > 9223372036854775807n) throw new ApiError(400)
  return `${base}/${id}`
}

function summary(value) {
  if (typeof value?.id !== 'string' || !idPattern.test(value.id)
      || typeof value.documentNo !== 'string' || !states.has(value.status)
      || typeof value.supplierId !== 'string' || !idPattern.test(value.supplierId)
      || typeof value.supplierName !== 'string' || typeof value.totalAmount !== 'string'
      || !integerPattern.test(value.totalAmount) || typeof value.createdBy !== 'string'
      || !instant(value.createdAt) || !instant(value.updatedAt)) throw new ApiError(502)
  return value
}

function detail(value) {
  summary(value)
  if (!(value.notes === null || typeof value.notes === 'string')
      || !Array.isArray(value.items) || !value.items.every(row =>
        typeof row?.id === 'string' && idPattern.test(row.id)
        && typeof row.productId === 'string' && idPattern.test(row.productId)
        && typeof row.sku === 'string' && typeof row.productName === 'string'
        && typeof row.quantity === 'string' && integerPattern.test(row.quantity) && row.quantity !== '0'
        && typeof row.unitCost === 'string' && integerPattern.test(row.unitCost)
        && typeof row.lineTotal === 'string' && integerPattern.test(row.lineTotal))
      || !['confirmedAt', 'cancelledAt'].every(key => value[key] === null || instant(value[key]))
      || !['confirmedBy', 'cancelledBy'].every(key => value[key] === null || typeof value[key] === 'string')
      || !Array.isArray(value.allowedActions) || !value.allowedActions.every(action => actions.includes(action))) {
    throw new ApiError(502)
  }
  return value
}

export function createPurchaseClient(fetchRequest = globalThis.fetch.bind(globalThis)) {
  const request = createApiTransport(fetchRequest,
    ['supplierId', 'notes', 'productId', 'quantity', 'unitCost', 'reason'])
  const auth = createAuthClient(fetchRequest)

  async function mutate(url, method, values) {
    const csrf = await auth.refreshCsrf()
    const body = values == null ? undefined : JSON.stringify(values)
    return detail(await request(url, {
      method,
      headers: { [csrf.headerName]: csrf.token, ...(body ? { 'Content-Type': 'application/json' } : {}) },
      ...(body ? { body } : {}),
    }))
  }

  return {
    async list({ status = '', from = '', to = '', page = 0, size = 20 } = {}, options = {}) {
      const params = new URLSearchParams({ page: String(page), size: String(size) })
      if (status) params.set('status', status)
      if (from) params.set('from', from)
      if (to) params.set('to', to)
      const result = await request(`${base}?${params}`, options)
      validateListPage(result, page, size)
      if (!Array.isArray(result.allowedActions) || !result.allowedActions.every(action => typeof action === 'string')) throw new ApiError(502)
      return {
        ...result,
        items: result.items.map(summary),
        allowedActions: actions.filter(action => result.allowedActions.includes(action)),
      }
    },
    async detail(id, options = {}) { return detail(await request(path(id), options)) },
    create(values) { return mutate(base, 'POST', values) },
    update(id, values) { return mutate(path(id), 'PUT', values) },
    addItem(id, values) { return mutate(`${path(id)}/items`, 'POST', values) },
    updateItem(id, itemId, values) {
      if (typeof itemId !== 'string' || !idPattern.test(itemId)) throw new ApiError(400)
      return mutate(`${path(id)}/items/${itemId}`, 'PUT', values)
    },
    deleteItem(id, itemId) {
      if (typeof itemId !== 'string' || !idPattern.test(itemId)) throw new ApiError(400)
      return mutate(`${path(id)}/items/${itemId}`, 'DELETE')
    },
    confirm(id) { return mutate(`${path(id)}/confirm`, 'POST') },
    cancel(id, reason) { return mutate(`${path(id)}/cancel`, 'POST', { reason }) },
  }
}

export const purchaseClient = createPurchaseClient()
