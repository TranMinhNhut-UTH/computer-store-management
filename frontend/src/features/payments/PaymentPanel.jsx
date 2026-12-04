import { useEffect, useRef, useState } from 'react'
import { paymentClient, paymentMethods, validPaymentAmount } from '../../api/payments.js'
import { Button } from '../../components/ui/Button.jsx'
import { TextInput } from '../../components/ui/TextInput.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'

const currency = new Intl.NumberFormat('vi-VN')
const dateTime = new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' })
const money = value => value === null ? 'Không áp dụng' : currency.format(BigInt(value)) + ' ₫'

export function PaymentPanel({ orderId, permissions = [], client = paymentClient }) {
  if (!permissions.includes('PAYMENT_READ')) return null
  return <OrderPayments key={orderId} orderId={orderId} client={client}
    canRecord={permissions.includes('PAYMENT_CREATE')} />
}

function OrderPayments({ orderId, client, canRecord }) {
  const [page, setPage] = useState(0)
  const [revision, setRevision] = useState(0)
  const [result, setResult] = useState(null)
  const [loading, setLoading] = useState(true)
  const [readError, setReadError] = useState('')
  const [writeError, setWriteError] = useState('')
  const [notice, setNotice] = useState('')
  const [amount, setAmount] = useState('')
  const [method, setMethod] = useState('CASH')
  const [saving, setSaving] = useState(false)
  const [retry, setRetry] = useState(null)
  const inFlight = useRef(false)

  useEffect(() => {
    const controller = new AbortController()
    setLoading(true)
    setReadError('')
    client.history(orderId, { page }, { signal: controller.signal }).then(data => {
      if (controller.signal.aborted) return
      if (page > 0 && page >= data.totalPages) setPage(Math.max(0, data.totalPages - 1))
      else setResult(data)
    }).catch(() => {
      if (controller.signal.aborted) return
      setResult(null)
      setReadError('Không thể tải lịch sử thanh toán.')
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false)
    })
    return () => controller.abort()
  }, [client, orderId, page, revision])

  const payable = result && ['CONFIRMED', 'COMPLETED'].includes(result.orderStatus)
    && result.outstandingAmount !== null && BigInt(result.outstandingAmount) > 0n
  const valid = payable && validPaymentAmount(amount) && BigInt(amount) <= BigInt(result.outstandingAmount)

  async function submit(event) {
    event.preventDefault()
    if (inFlight.current || !canRecord || (!retry && (!valid || loading || readError))) return
    inFlight.current = true
    setSaving(true)
    setWriteError('')
    setNotice('')
    let intent = retry
    try {
      intent ??= { amount, method, requestKey: globalThis.crypto.randomUUID() }
      await client.record(orderId, intent)
      setRetry(null)
      setAmount('')
      setNotice('Đã ghi nhận khoản thanh toán.')
      setLoading(true)
      setPage(0)
      setRevision(value => value + 1)
    } catch (error) {
      const uncertain = intent && (retry || !error.status || error.status >= 500)
      if (uncertain) {
        setRetry(intent)
        setWriteError('Chưa xác nhận kết quả. Hãy thử lại cùng yêu cầu. Nếu rời màn hình, kiểm tra lịch sử trước khi ghi khoản mới.')
      } else {
        setWriteError(error.status === 409 ? 'Không thể ghi khoản thu với số dư hoặc trạng thái hiện tại.'
          : error.status === 403 ? 'Bạn không có quyền ghi khoản thu.' : 'Không thể ghi nhận khoản thanh toán.')
        if (error.status === 409) setRevision(value => value + 1)
      }
    } finally {
      inFlight.current = false
      setSaving(false)
    }
  }

  return <section className="csm-card" aria-label="Thanh toán">
    <h2>Thanh toán</h2>
    {loading && <p role="status">Đang tải thanh toán…</p>}
    {readError && <><p role="alert">{readError}</p>
      <Button variant="secondary" onClick={() => setRevision(value => value + 1)}>Tải lại</Button></>}
    {notice && <p role="status">{notice}</p>}
    {writeError && <p role="alert">{writeError}</p>}
    {result && <>
      <dl>
        <dt>Tổng tiền đơn</dt><dd>{money(result.orderTotal)}</dd>
        <dt>Đã thu ròng</dt><dd>{money(result.paidAmount)}</dd>
        <dt>Còn phải thu</dt><dd>{money(result.outstandingAmount)}</dd>
      </dl>
      <h3>Lịch sử thanh toán</h3>
      {result.items.length === 0 ? <p>Chưa có khoản thanh toán.</p>
        : <ul>{result.items.map(item => <li key={item.paymentNo}>
          {item.paymentNo} · {money(item.amount)} · {paymentMethods[item.method]} · {dateTime.format(new Date(item.paidAt))}
          {' · '}{item.status === 'VOIDED' ? 'Đã vô hiệu' : 'Đã ghi nhận'}
        </li>)}</ul>}
      <RecordPagination result={result} noun="khoản thanh toán" onPage={next => { setLoading(true); setPage(next) }} />
    </>}
    {canRecord && (payable || retry) && <form onSubmit={submit}>
      <fieldset disabled={saving || Boolean(retry)}>
        <TextInput label="Số tiền thu" value={amount} inputMode="numeric" maxLength={19}
          onChange={event => setAmount(event.target.value)} />
        <label className="csm-field">Phương thức
          <select value={method} onChange={event => setMethod(event.target.value)}>
            {Object.entries(paymentMethods).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
        </label>
      </fieldset>
      {amount && !valid && !retry && <p>Số tiền phải là số nguyên dương và không vượt số còn phải thu.</p>}
      <Button type="submit" loading={saving} disabled={!retry && (!valid || loading || Boolean(readError))}>
        {retry ? 'Thử lại khoản thu' : 'Ghi nhận thanh toán'}
      </Button>
    </form>}
  </section>
}
