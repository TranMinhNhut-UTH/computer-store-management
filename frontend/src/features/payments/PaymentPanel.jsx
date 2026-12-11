import './payment-panel.css'
import { DocumentCode } from '../../components/ui/DocumentCode.jsx'
import { formatVietnameseDate } from '../../format/vietnameseDate.js'
import { formatVnd } from '../../format/display.js'
import { SuccessNotice } from '../../components/ui/SuccessNotice.jsx'
import { useEffect, useRef, useState } from 'react'
import { paymentClient, paymentMethods, validPaymentAmount } from '../../api/payments.js'
import { Button } from '../../components/ui/Button.jsx'
import { TextInput } from '../../components/ui/TextInput.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'

const money = formatVnd

export function PaymentPanel({ orderId, permissions = [], client = paymentClient, refreshKey = 0 }) {
  if (!permissions.includes('PAYMENT_READ')) return null
  return <OrderPayments key={orderId} orderId={orderId} client={client}
    canRecord={permissions.includes('PAYMENT_CREATE')} refreshKey={refreshKey} />
}

function OrderPayments({ orderId, client, canRecord, refreshKey }) {
  const storageKey = 'csm:payment-request:' + orderId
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
  const [pendingKey, setPendingKey] = useState(() => {
    try { return window.sessionStorage.getItem(storageKey) } catch { return null }
  })
  const inFlight = useRef(false)

  useEffect(() => {
    const controller = new AbortController()
    setLoading(true)
    setReadError('')
    client.history(orderId, { page }, { signal: controller.signal }).then(data => {
      if (controller.signal.aborted) return
      if (page > 0 && page >= data.totalPages) setPage(Math.max(0, data.totalPages - 1))
      else setResult(data)
    }).catch(error => {
      if (controller.signal.aborted) return
      setResult(null)
      setReadError(error.status === 403 ? 'Bạn không có quyền xem thanh toán của đơn này.' : 'Không thể tải lịch sử thanh toán.')
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false)
    })
    return () => controller.abort()
  }, [client, orderId, page, revision, refreshKey])

  const payable = result && ['CONFIRMED', 'COMPLETED'].includes(result.orderStatus)
    && result.outstandingAmount !== null && BigInt(result.outstandingAmount) > 0n
  const valid = validPaymentAmount(amount)
    && (pendingKey || (payable && BigInt(amount) <= BigInt(result.outstandingAmount)))

  async function submit(event) {
    event.preventDefault()
    if (inFlight.current || !canRecord || (!retry && (!valid || loading || readError))) return
    inFlight.current = true
    setSaving(true)
    setWriteError('')
    setNotice('')
    let intent = retry
    let wasPending = Boolean(retry || pendingKey)
    let submitted = false
    try {
      const savedKey = window.sessionStorage.getItem(storageKey)
      wasPending ||= Boolean(savedKey)
      intent ??= { amount, method, requestKey: savedKey || pendingKey || globalThis.crypto.randomUUID() }
      window.sessionStorage.setItem(storageKey, intent.requestKey)
      submitted = true
      await client.record(orderId, intent)
      window.sessionStorage.removeItem(storageKey)
      setRetry(null)
      setPendingKey(null)
      setAmount('')
      setNotice('Đã ghi nhận khoản thanh toán.')
      setLoading(true)
      setPage(0)
      setRevision(value => value + 1)
    } catch (error) {
      const uncertain = submitted && (wasPending || !error.status || error.status >= 500)
      if (uncertain) {
        setRetry(intent)
        setPendingKey(intent.requestKey)
        setWriteError('Chưa xác nhận kết quả. Hãy thử lại cùng yêu cầu hoặc kiểm tra lịch sử trước.')
      } else {
        if (submitted) window.sessionStorage.removeItem(storageKey)
        setWriteError(!submitted ? 'Không thể lưu mã yêu cầu an toàn. Chưa gửi khoản thu.'
          : error.status === 409 ? 'Không thể ghi khoản thu với số dư hoặc trạng thái hiện tại.'
          : error.status === 403 ? 'Bạn không có quyền ghi khoản thu.' : 'Không thể ghi nhận khoản thanh toán.')
        if (error.status === 409) setRevision(value => value + 1)
      }
    } finally {
      inFlight.current = false
      setSaving(false)
    }
  }

  return <section className="csm-card payment-panel" aria-label="Thanh toán">
    <h2>Thanh toán</h2>
    {loading && <p role="status">Đang tải thanh toán…</p>}
    {readError && <><p role="alert">{readError}</p>
      <Button variant="secondary" onClick={() => setRevision(value => value + 1)}>Tải lại</Button></>}
    {notice && <SuccessNotice>{notice}</SuccessNotice>}
    {writeError && <p role="alert">{writeError}</p>}
    {result && <>
      <dl className="payment-summary">
        <div><dt>Tổng tiền đơn</dt><dd>{money(result.orderTotal)}</dd></div>
        <div><dt>Đã thu ròng</dt><dd>{money(result.paidAmount)}</dd></div>
        <div><dt>Còn phải thu</dt><dd>{money(result.outstandingAmount)}</dd></div>
      </dl>
      <h3>Lịch sử thanh toán</h3>
      {result.items.length === 0 ? <p>Chưa có khoản thanh toán.</p>
        : <div className="payment-history" role="region" aria-label="Lịch sử thanh toán" tabIndex={0}>
          <table>
            <thead><tr><th scope="col">Mã khoản thu</th><th scope="col">Số tiền</th><th scope="col">Phương thức</th>
              <th scope="col">Thời điểm</th><th scope="col">Trạng thái</th></tr></thead>
            <tbody>{result.items.map(item => <tr key={item.paymentNo}>
              <th scope="row"><DocumentCode value={item.paymentNo} /></th><td>{money(item.amount)}</td>
              <td>{paymentMethods[item.method]}</td><td>{formatVietnameseDate(item.paidAt, { withTime: true })}</td>
              <td>{item.status === 'VOIDED' ? 'Đã vô hiệu' : 'Đã ghi nhận'}</td>
            </tr>)}</tbody>
          </table>
        </div>}
      <RecordPagination result={result} noun="khoản thanh toán" onPage={next => { setLoading(true); setPage(next) }} />
    </>}
    {canRecord && pendingKey && !retry && <p role="status">Có khoản thu chưa xác nhận. Kiểm tra lịch sử, sau đó nhập lại đúng số tiền và phương thức để thử lại với cùng mã yêu cầu.</p>}
    {canRecord && !readError && (payable || retry || pendingKey) && <form className="payment-form" onSubmit={submit}>
      <fieldset disabled={saving || Boolean(retry)}>
        {result && !retry && !pendingKey && <Button variant="secondary" onClick={()=>setAmount(result.outstandingAmount)}>Điền số còn phải thu</Button>}
        <TextInput required label="Số tiền thu" value={amount} inputMode="numeric" maxLength={19}
          error={amount && !valid && !retry ? 'Nhập số nguyên dương không vượt số còn phải thu.' : undefined}
          onChange={event => setAmount(event.target.value)} />
        <label className="csm-field">Phương thức
          <select value={method} onChange={event => setMethod(event.target.value)}>
            {Object.entries(paymentMethods).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
        </label>
      </fieldset>
      <Button type="submit" loading={saving} disabled={!retry && (!valid || loading || Boolean(readError))}>
        {retry || pendingKey ? 'Thử lại khoản thu' : 'Ghi nhận thanh toán'}
      </Button>
    </form>}
  </section>
}
