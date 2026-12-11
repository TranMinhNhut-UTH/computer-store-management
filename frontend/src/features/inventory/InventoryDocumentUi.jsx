import { formatQuantity } from '../../format/display.js'

export const inventoryStatusVariant = status => ({ COMPLETED:'success', APPROVED:'success', IN_PROGRESS:'info',
  PENDING_APPROVAL:'warning', PENDING:'warning', CANCELLED:'error', REJECTED:'error' })[status] ?? 'neutral'

export function SignedQuantity({ value }) {
  if (value == null) return '—'
  const number = BigInt(value)
  return <span className={number > 0n ? 'csm-quantity-positive' : number < 0n ? 'csm-quantity-negative' : undefined}>
    {number > 0n ? '+' : ''}{formatQuantity(value)}
  </span>
}

// Existing APIs expose pages only; complete the read before claiming an eligible total.
export async function readAllPages(load, signal) {
  const rows = new Map()
  for (let page = 0; ; page++) {
    if (signal.aborted) throw new DOMException('Aborted', 'AbortError')
    const data = await load({ page, size:100 }, { signal })
    data.items.forEach(row => rows.set(row.id ?? row.productId, row))
    if (page + 1 >= data.totalPages) return [...rows.values()]
  }
}
