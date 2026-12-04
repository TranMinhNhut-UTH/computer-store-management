import { ApiError, createApiTransport, validateListPage } from './client.js'
import { createAuthClient } from './auth.js'

const integer = /^(0|[1-9][0-9]*)$/
const signedInteger = /^(0|-?[1-9][0-9]*)$/
const keyPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i
export const paymentMethods = Object.freeze({ CASH: 'Tiền mặt', BANK_TRANSFER: 'Chuyển khoản', CARD: 'Thẻ' })
export const validPaymentAmount = value => typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value)

function path(id) {
  if (typeof id !== 'string' || !validPaymentAmount(id) || BigInt(id) > 9223372036854775807n) throw new ApiError(400)
  return '/api/v1/sales-orders/' + id + '/payments'
}

function validBalance(value) {
  return typeof value?.paidAmount === 'string' && signedInteger.test(value.paidAmount)
    && (value.outstandingAmount === null
      || (typeof value.outstandingAmount === 'string' && signedInteger.test(value.outstandingAmount)))
}

function validItem(item) {
  return typeof item?.paymentNo === 'string' && validPaymentAmount(item.amount)
    && Object.hasOwn(paymentMethods, item.method) && ['RECORDED', 'VOIDED'].includes(item.status)
    && typeof item.paidAt === 'string' && Number.isFinite(Date.parse(item.paidAt))
}

export function createPaymentClient(fetchRequest = globalThis.fetch.bind(globalThis)) {
  const request = createApiTransport(fetchRequest)
  const auth = createAuthClient(fetchRequest)
  return {
    async history(orderId, { page = 0, size = 20 } = {}, options = {}) {
      const query = new URLSearchParams({ page: String(page), size: String(size) })
      const result = await request(path(orderId) + '?' + query, options)
      validateListPage(result, page, size)
      if (!validBalance(result) || result.orderId !== orderId || typeof result.orderTotal !== 'string'
          || !integer.test(result.orderTotal) || !['DRAFT', 'CONFIRMED', 'COMPLETED', 'CANCELLED'].includes(result.orderStatus)
          || !result.items.every(validItem)) throw new ApiError(502)
      return result
    },
    async record(orderId, { amount, method, requestKey }) {
      const url = path(orderId)
      if (!validPaymentAmount(amount) || !Object.hasOwn(paymentMethods, method)
          || typeof requestKey !== 'string' || !keyPattern.test(requestKey)) throw new ApiError(400)
      const csrf = await auth.refreshCsrf()
      const result = await request(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token, 'Idempotency-Key': requestKey },
        body: JSON.stringify({ amount, method }),
      })
      if (!validBalance(result) || !validItem(result.payment) || typeof result.replayed !== 'boolean'
          || result.paymentNo !== result.payment.paymentNo || result.payment.amount !== amount
          || result.payment.method !== method) throw new ApiError(502)
      return result
    },
  }
}

export const paymentClient = createPaymentClient()
