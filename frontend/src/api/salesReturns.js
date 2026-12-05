import { createAuthClient } from './auth.js'
import { ApiError, createApiTransport } from './client.js'

const base = '/api/v1/sales-orders'
const idPattern = /^[1-9][0-9]{0,18}$/
const integerPattern = /^(0|[1-9][0-9]{0,18})$/
const actions = ['RETURN_CREATE', 'RETURN_UPDATE', 'RETURN_CONFIRM', 'RETURN_CANCEL']
const states = new Set(['DRAFT', 'CONFIRMED', 'CANCELLED'])
const instant = value => typeof value === 'string' && Number.isFinite(Date.parse(value))

function path(id) {
  if (typeof id !== 'string' || !idPattern.test(id) || BigInt(id) > 9223372036854775807n) {
    throw new ApiError(400)
  }
  return `${base}/${id}/returns`
}

function detail(value) {
  if (typeof value?.id !== 'string' || !idPattern.test(value.id)
      || typeof value.orderId !== 'string' || !idPattern.test(value.orderId)
      || typeof value.returnNo !== 'string' || typeof value.orderNo !== 'string'
      || !states.has(value.status) || typeof value.reason !== 'string'
      || typeof value.totalRefundAmount !== 'string' || !integerPattern.test(value.totalRefundAmount)
      || typeof value.createdBy !== 'string' || !instant(value.createdAt) || !instant(value.updatedAt)
      || !Array.isArray(value.items) || !value.items.every(row =>
        typeof row?.id === 'string' && idPattern.test(row.id)
        && typeof row.salesOrderItemId === 'string' && idPattern.test(row.salesOrderItemId)
        && typeof row.productId === 'string' && idPattern.test(row.productId)
        && typeof row.sku === 'string' && typeof row.productName === 'string'
        && typeof row.soldQuantity === 'string' && integerPattern.test(row.soldQuantity)
        && typeof row.previouslyReturnedQuantity === 'string' && integerPattern.test(row.previouslyReturnedQuantity)
        && typeof row.quantity === 'string' && integerPattern.test(row.quantity) && row.quantity !== '0'
        && typeof row.restockQuantity === 'string' && integerPattern.test(row.restockQuantity)
        && typeof row.unitRefundAmount === 'string' && integerPattern.test(row.unitRefundAmount)
        && typeof row.lineRefundAmount === 'string' && integerPattern.test(row.lineRefundAmount))
      || !(value.confirmedBy === null || typeof value.confirmedBy === 'string')
      || !(value.confirmedAt === null || instant(value.confirmedAt))
      || !(value.cancelledBy === null || typeof value.cancelledBy === 'string')
      || !(value.cancelledAt === null || instant(value.cancelledAt))
      || !(value.cancelReason === null || typeof value.cancelReason === 'string')
      || !Array.isArray(value.allowedActions) || !value.allowedActions.every(action => actions.includes(action))) {
    throw new ApiError(502)
  }
  return value
}

export function createSalesReturnsClient(fetchRequest = globalThis.fetch.bind(globalThis)) {
  const request = createApiTransport(fetchRequest, ['reason', 'salesOrderItemId', 'quantity', 'restockQuantity'])
  const auth = createAuthClient(fetchRequest)

  async function mutate(url, method, values) {
    const csrf = await auth.refreshCsrf()
    const body = values == null ? undefined : JSON.stringify(Object.fromEntries(
      ['reason', 'salesOrderItemId', 'quantity', 'restockQuantity']
        .filter(field => values[field] !== undefined)
        .map(field => [field, values[field]])))
    return detail(await request(url, {
      method,
      headers: { [csrf.headerName]: csrf.token, ...(body ? { 'Content-Type': 'application/json' } : {}) },
      ...(body ? { body } : {}),
    }))
  }

  return {
    async list(orderId, options = {}) {
      const result = await request(path(orderId), options)
      if (!Array.isArray(result)) throw new ApiError(502)
      return result.map(detail)
    },
    async detail(orderId, returnId, options = {}) {
      if (typeof returnId !== 'string' || !idPattern.test(returnId) || BigInt(returnId) > 9223372036854775807n) {
        throw new ApiError(400)
      }
      return detail(await request(`${path(orderId)}/${returnId}`, options))
    },
    create(orderId, values) { return mutate(path(orderId), 'POST', values) },
    update(orderId, returnId, values) {
      return mutate(`${path(orderId)}/${checkedId(returnId)}`, 'PUT', values)
    },
    addItem(orderId, returnId, values) {
      return mutate(`${path(orderId)}/${checkedId(returnId)}/items`, 'POST', values)
    },
    updateItem(orderId, returnId, itemId, values) {
      return mutate(`${path(orderId)}/${checkedId(returnId)}/items/${checkedId(itemId)}`, 'PUT', values)
    },
    deleteItem(orderId, returnId, itemId) {
      return mutate(`${path(orderId)}/${checkedId(returnId)}/items/${checkedId(itemId)}`, 'DELETE')
    },
    confirm(orderId, returnId) { return mutate(`${path(orderId)}/${checkedId(returnId)}/confirm`, 'POST') },
    cancel(orderId, returnId, reason) {
      return mutate(`${path(orderId)}/${checkedId(returnId)}/cancel`, 'POST', { reason })
    },
  }
}

function checkedId(id) {
  if (typeof id !== 'string' || !idPattern.test(id) || BigInt(id) > 9223372036854775807n) {
    throw new ApiError(400)
  }
  return id
}

export const salesReturnsClient = createSalesReturnsClient()
