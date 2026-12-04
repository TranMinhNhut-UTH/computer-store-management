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
const money = value => exact(value) + ' ₫'

export function RevenueReportPanel({ client = reportsClient }) {
  const [query, setQuery] = useState(null)
  const [result, setResult] = useState(null)
  const [inputError, setInputError] = useState('')
  const current = result?.query === query ? result : null
  const data = current?.data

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
    <form className="reports-movement-filters" onSubmit={submit}>
      <label className="csm-field">Từ ngày<input type="date" name="fromDate" required /></label>
      <label className="csm-field">Đến ngày<input type="date" name="toDate" required /></label>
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
      <dl>
        <dt>Doanh thu trước hàng trả</dt><dd>{money(data.summary.grossRevenue)}</dd>
        <dt>Giá trị hàng trả</dt><dd>{money(data.summary.returnValue)}</dd>
        <dt>Doanh thu thuần</dt><dd>{money(data.summary.netRevenue)}</dd>
        <dt>Số đã bán</dt><dd>{exact(data.summary.quantitySold)}</dd>
        <dt>Số đã trả</dt><dd>{exact(data.summary.quantityReturned)}</dd>
        <dt>Số bán ròng</dt><dd>{exact(data.summary.netQuantity)}</dd>
      </dl>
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
