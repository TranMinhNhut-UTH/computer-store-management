import { DateFormatHint } from '../../components/ui/TextInput.jsx'
import { formatVnd } from '../../format/display.js'
import { RequiredMark } from '../../components/ui/TextInput.jsx'
import './reports.css'
import { useEffect, useState } from 'react'
import { reportsClient } from '../../api/reports.js'
import { Button } from '../../components/ui/Button.jsx'
import { Card } from '../../components/ui/Card.jsx'
import { EmptyState } from '../../components/ui/EmptyState.jsx'
import { ListError } from '../../components/ui/ListError.jsx'
import { LoadingState } from '../../components/ui/LoadingState.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'

const numbers = new Intl.NumberFormat('vi-VN')
const exact = value => numbers.format(BigInt(value))
const money = formatVnd
export function revenueDates(preset, now = new Date()) {
  const parts = Object.fromEntries(new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(now).map(part => [part.type, part.value]))
  const toDate = parts.year + '-' + parts.month + '-' + parts.day
  const start = new Date(toDate + 'T00:00:00Z')
  if (preset === 'week') start.setUTCDate(start.getUTCDate() - 6)
  if (preset === 'month') start.setUTCDate(1)
  return { fromDate: start.toISOString().slice(0, 10), toDate }
}

export function RevenueReportPanel({ client = reportsClient }) {
  const [preset, setPreset] = useState('today')
  const [dates, setDates] = useState(() => revenueDates('today'))
  const [query, setQuery] = useState(() => ({ ...revenueDates('today'), page: 0 }))
  const [result, setResult] = useState(null)
  const [inputError, setInputError] = useState('')
  const current = result?.query === query ? result : null
  const data = current?.data
  const chartMax = data?.items.reduce((max, row) => [BigInt(row.quantitySold), BigInt(row.quantityReturned)]
    .reduce((largest, value) => value > largest ? value : largest, max), 0n) ?? 0n

  useEffect(() => {
    if (!query) return
    const controller = new AbortController()
    client.getRevenue(query, { signal: controller.signal }).then(
      value => {
        if (controller.signal.aborted) return
        if (query.page > 0 && query.page >= value.totalPages) {
          setQuery(previous => previous === query ? { ...query, page: Math.max(0, value.totalPages - 1) } : previous)
        } else setResult({ query, data: value })
      },
      error => { if (!controller.signal.aborted) setResult({ query, error }) },
    )
    return () => controller.abort()
  }, [client, query])

  function submit(event) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const fromDate = fields.get('fromDate')
    const toDate = fields.get('toDate')
    if (!fromDate || !toDate || fromDate > toDate) {
      setInputError('Chọn khoảng ngày hợp lệ.')
      return
    }
    setInputError('')
    setQuery({ fromDate, toDate, page: 0 })
  }

  return <Card className="reports-breakdown">
    <h2 id="reports-revenue">Doanh thu và số lượng bán, trả</h2>
    <label className="csm-field">Khoảng thời gian<select value={preset} onChange={event => {
      const value = event.target.value
      setPreset(value)
      if (value !== 'custom') {
        const range = revenueDates(value)
        setDates(range); setQuery({ ...range, page: 0 }); setInputError('')
      }
    }}>
      <option value="today">Hôm nay</option><option value="week">7 ngày qua</option>
      <option value="month">Tháng này</option><option value="custom">Tùy chỉnh</option>
    </select></label>
    <form className="reports-movement-filters" onSubmit={submit}>
      <label className="csm-field">Từ ngày<RequiredMark /><DateFormatHint /><input type="date" name="fromDate" required value={dates.fromDate} onChange={event => { setPreset('custom'); setDates({ ...dates, fromDate: event.target.value }) }} /></label>
      <label className="csm-field">Đến ngày<RequiredMark /><DateFormatHint /><input type="date" name="toDate" required value={dates.toDate} onChange={event => { setPreset('custom'); setDates({ ...dates, toDate: event.target.value }) }} /></label>
      <Button type="submit">Xem báo cáo</Button>
    </form>
    <p className="csm-muted">Khoảng ngày tính theo giờ Việt Nam.</p>
    {inputError && <p role="alert">{inputError}</p>}
    {query && !current && <LoadingState label="Đang tải doanh thu…" />}
    {current?.error && <ListError status={current.error.status} onRetry={() => setQuery({ ...query })}
      message={current.error.status === 403 ? 'Bạn không có quyền xem báo cáo này.'
        : current.error.status === 409 ? 'Dữ liệu trả hàng trong kỳ không nhất quán. Chưa thể hiển thị báo cáo.'
        : current.error.status === 400 ? 'Khoảng ngày báo cáo không hợp lệ.' : 'Không thể tải báo cáo doanh thu.'} />}
    {data && <>
      <dl className="revenue-kpis">
        {[['Doanh thu gộp', data.summary.grossRevenue, money], ['Giá trị hàng trả', data.summary.returnValue, money],
          ['Doanh thu thuần', data.summary.netRevenue, money], ['Đã bán', data.summary.quantitySold, exact],
          ['Đã trả', data.summary.quantityReturned, exact], ['Bán ròng', data.summary.netQuantity, exact]]
          .map(([label, value, format]) => <div key={label}><dt>{label}</dt><dd>{format(value)}</dd></div>)}
      </dl>
      {data.items.length > 0 && <div className="revenue-chart">
        <h3>Số lượng đã bán và đã trả theo sản phẩm</h3>
        <p className="csm-muted">Các sản phẩm trên trang {data.page + 1}. Tổng KPI áp dụng toàn khoảng ngày đã chọn.</p>
        {data.items.map(row => {
          const width = value => chartMax === 0n ? '0%' : String(BigInt(value) * 100n / chartMax) + '%'
          return <div key={row.productId}><strong>{row.sku} — {row.productName}</strong>
            <div>Đã bán {exact(row.quantitySold)}<span className="revenue-bar" style={{ width: width(row.quantitySold) }} /></div>
            <div>Đã trả {exact(row.quantityReturned)}<span className="revenue-bar revenue-bar--returned" style={{ width: width(row.quantityReturned) }} /></div>
          </div>
        })}
      </div>}
      {data.items.length === 0 ? <EmptyState title="Không có sản phẩm bán hoặc trả trong khoảng ngày này" />
        : <div className="reports-table reports-stock-table" role="region" aria-labelledby="reports-revenue" tabIndex={0}>
          <table aria-labelledby="reports-revenue">
            <thead><tr><th scope="col">SKU / Sản phẩm</th><th scope="col">Đã bán</th>
              <th scope="col">Đã trả</th><th scope="col">Bán ròng</th></tr></thead>
            <tbody>{data.items.map(row => <tr key={row.productId}>
              <th scope="row"><span className="csm-muted">{row.sku}</span>{row.productName}</th>
              <td>{exact(row.quantitySold)}</td><td>{exact(row.quantityReturned)}</td><td>{exact(row.netQuantity)}</td>
            </tr>)}</tbody>
          </table>
        </div>}
      <RecordPagination result={data} noun="sản phẩm" onPage={page => setQuery({ ...query, page })} />
    </>}
  </Card>
}
