const integer = new Intl.NumberFormat('vi-VN')
export const formatQuantity = value => integer.format(BigInt(value))
export const formatVnd = value => `${formatQuantity(value)} ₫`
// datetime-local represents wall time in Vietnam, never the browser's local timezone.
export function vietnamLocalToUtc(value) {
  return value ? new Date(`${value}:00+07:00`).toISOString().replace('Z', '') : ''
}
