import { ApiError, createApiTransport, validateListPage } from './client.js'

const base = '/api/v1/reports'

export const overviewKeys = ['products', 'categories', 'suppliers', 'customers']
export const movementLabels = {
  PURCHASE_IN: 'Nhập hàng', SALE_OUT: 'Xuất bán', RETURN_IN: 'Nhập hàng trả',
  ADJUSTMENT_IN: 'Điều chỉnh tăng', ADJUSTMENT_OUT: 'Điều chỉnh giảm', SALE_CANCEL_IN: 'Nhập lại do hủy đơn',
}

const isCount = value => Number.isSafeInteger(value) && value >= 0
const isBreakdown = value => [value?.total, value?.active, value?.inactive].every(isCount)
  && value.total === value.active + value.inactive
const isQuantity = value => typeof value === 'string' && /^(0|[1-9][0-9]*)$/.test(value)
const signedInteger = value => typeof value === 'string' && /^(0|-?[1-9][0-9]*)$/.test(value)
const isDifference = (total, a, b) => signedInteger(total) && isQuantity(a) && isQuantity(b)
  && BigInt(total) === BigInt(a) - BigInt(b)

function isStockBalance(row) {
  if (!['sku', 'productName'].every(key => typeof row?.[key] === 'string')
      || !isQuantity(row.quantityOnHand) || !isQuantity(row.minStockLevel)) return false
  const quantity = BigInt(row.quantityOnHand)
  const status = quantity === 0n ? 'OUT_OF_STOCK'
    : quantity <= BigInt(row.minStockLevel) ? 'LOW_STOCK' : 'NORMAL'
  return row.stockStatus === status
}

export function createReportsClient(fetchRequest) {
  const request = createApiTransport(fetchRequest)
  return {
    async getRevenue({ fromDate, toDate, page = 0, size = 20 }, options) {
      const params = new URLSearchParams({ fromDate, toDate, page: String(page), size: String(size) })
      const data = await request(base + '/revenue?' + params, options)
      validateListPage(data, page, size)
      const summary = data.summary
      if (!isDifference(summary?.netRevenue, summary?.grossRevenue, summary?.returnValue)
          || !isDifference(summary?.netQuantity, summary?.quantitySold, summary?.quantityReturned)
          || !data.items.every(row => typeof row?.productId === 'string' && /^[1-9][0-9]*$/.test(row.productId)
            && typeof row.sku === 'string' && typeof row.productName === 'string'
            && isDifference(row.netQuantity, row.quantitySold, row.quantityReturned))) throw new ApiError(502)
      return data
    },
    async canViewOverview(options) {
      return await request(base + '/access', options) === null
    },
    async getOverview(options) {
      const data = await request(base + '/overview', options)
      if (!overviewKeys.every(key => isBreakdown(data?.[key])) || !Array.isArray(data?.productsByCategory)
          || !data.productsByCategory.every(row => typeof row?.code === 'string' && typeof row.name === 'string'
            && isBreakdown(row.products))) throw new ApiError(502)
      return data
    },
    async getInventory({ page = 0, size = 20, filter = 'LOW' } = {}, options) {
      const params = new URLSearchParams({ page: String(page), size: String(size) })
      if (filter !== 'LOW') params.set('filter', filter)
      const data = await request(base + '/inventory?' + params, options)
      validateListPage(data, page, size)
      const { summary } = data
      const total = { ALL: summary?.activeSkus, LOW: summary?.lowStockSkus, OUT: summary?.outOfStockSkus }[filter]
      if (![summary?.activeSkus, summary?.outOfStockSkus, summary?.lowStockSkus].every(isCount)
          || !isQuantity(summary.totalQuantity) || summary.outOfStockSkus > summary.lowStockSkus
          || summary.lowStockSkus > summary.activeSkus || total !== data.totalElements
          || !data.items.every(row => typeof row?.categoryName === 'string' && isStockBalance(row)
            && (filter === 'ALL' || (filter === 'LOW' && row.stockStatus !== 'NORMAL')
              || (filter === 'OUT' && row.stockStatus === 'OUT_OF_STOCK')))) throw new ApiError(502)
      return data
    },
    async getProductStock(productId, options) {
      if (typeof productId !== 'string' || !/^[1-9][0-9]{0,18}$/.test(productId)) throw new ApiError(400)
      const data = await request(`${base}/inventory/products/${productId}`, options)
      if (data?.productId !== productId || !isStockBalance(data)) throw new ApiError(502)
      return data
    },
    async getMovements({ page = 0, size = 20, q, type, fromDate, toDate } = {}, options) {
      const params = new URLSearchParams({ page: String(page), size: String(size) })
      for (const [key, value] of Object.entries({ q, type, fromDate, toDate })) {
        if (value) params.set(key, value)
      }
      const data = await request(base + '/inventory/movements?' + params, options)
      validateListPage(data, page, size)
      if (!data.items.every(row => typeof row?.sku === 'string' && typeof row.productName === 'string'
          && Object.hasOwn(movementLabels, row.movementType)
          && typeof row.quantityDelta === 'string' && /^-?[1-9][0-9]*$/.test(row.quantityDelta)
          && typeof row.occurredAt === 'string' && Number.isFinite(Date.parse(row.occurredAt)))) {
        throw new ApiError(502)
      }
      return data
    },
  }
}

export const reportsClient = createReportsClient()
