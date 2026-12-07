import { createApiTransport, ApiError, validateListPage } from './client.js'
const id = value => typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value) && BigInt(value) <= 9223372036854775807n
export function createRefundClient(fetchRequest = globalThis.fetch.bind(globalThis)) {
  const request = createApiTransport(fetchRequest)
  return { async history(orderId, returnId = null, { page = 0, size = 20 } = {}, options = {}) {
    if (!id(orderId) || returnId !== null && !id(returnId)) throw new ApiError(400)
    const path = `/api/v1/sales-orders/${orderId}${returnId ? `/returns/${returnId}` : ''}/refunds`
    const data = await request(`${path}?${new URLSearchParams({ page, size })}`, options)
    validateListPage(data, page, size)
    if (data.items.some(r => typeof r.refundNo !== 'string' || typeof r.amount !== 'string' || !/^[1-9][0-9]*$/.test(r.amount)
      || !['CASH', 'BANK_TRANSFER', 'CARD'].includes(r.method) || typeof r.refundedAt !== 'string' || !Number.isFinite(Date.parse(r.refundedAt)) || r.orderId !== orderId
      || returnId !== null && r.returnId !== returnId)) throw new ApiError(502)
    return data
  } }
}
export const refundClient = createRefundClient()
