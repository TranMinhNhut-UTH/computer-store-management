import { useEffect, useState } from 'react'
import { movementLabels, overviewKeys, reportsClient } from '../../api/reports.js'
import { ListError } from '../../components/ui/ListError.jsx'
import { Card } from '../../components/ui/Card.jsx'
import { EmptyState } from '../../components/ui/EmptyState.jsx'
import { LoadingState } from '../../components/ui/LoadingState.jsx'
import { PageHeader } from '../../components/ui/PageHeader.jsx'
import { RevenueReportPanel } from './RevenueReportPanel.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'
import { StatusBadge } from '../../components/ui/StatusBadge.jsx'
import { Button } from '../../components/ui/Button.jsx'
import { TextInput } from '../../components/ui/TextInput.jsx'
import { formatVietnameseDate } from '../../format/vietnameseDate.js'
import '../categories/categories.css'
import './reports.css'

const labels = { products: 'Sản phẩm', categories: 'Danh mục', suppliers: 'Nhà cung cấp', customers: 'Khách hàng' }
const numbers = new Intl.NumberFormat('vi-VN')
const stockFilters = {
  ALL: { label: 'Tất cả sản phẩm', noun: 'sản phẩm', empty: 'Không có sản phẩm đang kinh doanh' },
  LOW: { label: 'Tồn thấp', noun: 'sản phẩm tồn thấp', empty: 'Không có sản phẩm tồn thấp' },
  OUT: { label: 'Hết hàng', noun: 'sản phẩm hết hàng', empty: 'Không có sản phẩm hết hàng' },
}
const stockStatuses = {
  OUT_OF_STOCK: { label: 'Hết hàng', variant: 'error' },
  LOW_STOCK: { label: 'Tồn thấp', variant: 'warning' },
  NORMAL: { label: 'Bình thường', variant: 'success' },
}

function reportError(status, fallback) {
  if (status === 403) return 'Tài khoản hiện không có quyền xem báo cáo.'
  if (status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'
  return fallback
}

function InventoryReport() {
  const [query, setQuery] = useState({ page: 0, filter: 'LOW' })
  const [settled, setSettled] = useState(null)
  const current = settled?.query === query ? settled : null

  useEffect(() => {
    const controller = new AbortController()
    reportsClient.getInventory(query, { signal: controller.signal }).then(data => {
      if (controller.signal.aborted) return
      if (query.page > 0 && query.page >= data.totalPages) {
        setQuery(previous => previous === query ? { ...query, page: Math.max(0, data.totalPages - 1) } : previous)
      } else setSettled({ query, data })
    }).catch(error => {
      if (!controller.signal.aborted) setSettled({ query, error })
    })
    return () => controller.abort()
  }, [query])

  const { data, error } = current ?? {}
  const selected = stockFilters[query.filter]
  return <Card className="reports-breakdown" aria-labelledby="reports-inventory">
    <h2 id="reports-inventory">Tổng quan tồn kho</h2>
    <div className="csm-field reports-stock-filter">
      <label htmlFor="reports-stock-filter">Lọc sản phẩm theo tồn kho</label>
      <select id="reports-stock-filter" value={query.filter}
        onChange={event => setQuery({ page: 0, filter: event.target.value })}>
        {Object.entries(stockFilters).map(([value, { label }]) => <option key={value} value={value}>{label}</option>)}
      </select>
    </div>
    {!current && <LoadingState label="Đang tải báo cáo tồn kho…" />}
    {error && <ListError status={error.status} onRetry={() => setQuery({ ...query })}
      message={reportError(error.status, error.status === 409
        ? 'Có sản phẩm đang kinh doanh chưa có số dư tồn kho.'
        : 'Không thể tải báo cáo tồn kho.')} />}
    {data && <>
      <dl className="reports-inventory-metrics">
        <div><dt>SKU đang kinh doanh</dt><dd>{numbers.format(data.summary.activeSkus)}</dd></div>
        <div><dt>Tổng số lượng tồn</dt><dd>{numbers.format(BigInt(data.summary.totalQuantity))}</dd></div>
        <div><dt>SKU hết hàng</dt><dd>{numbers.format(data.summary.outOfStockSkus)}</dd></div>
        <div><dt>SKU tồn thấp (gồm hết hàng)</dt><dd>{numbers.format(data.summary.lowStockSkus)}</dd></div>
      </dl>
      <h3 id="reports-stock-list">{selected.label}</h3>
      {data.items.length === 0 ? <EmptyState title={selected.empty} /> : <>
        <div className="reports-table reports-stock-table" role="region" aria-labelledby="reports-stock-list" tabIndex={0}>
          <table aria-labelledby="reports-stock-list">
            <thead><tr>{['SKU / Sản phẩm', 'Danh mục', 'Tồn hiện tại', 'Ngưỡng tối thiểu', 'Trạng thái']
              .map(label => <th key={label} scope="col">{label}</th>)}</tr></thead>
            <tbody>{data.items.map(row => {
              const status = stockStatuses[row.stockStatus]
              return <tr key={row.sku}>
                <th scope="row"><span className="csm-muted">{row.sku}</span>{row.productName}</th>
                <td>{row.categoryName}</td>
                <td>{numbers.format(BigInt(row.quantityOnHand))}</td>
                <td>{numbers.format(BigInt(row.minStockLevel))}</td>
                <td><StatusBadge variant={status.variant}>{status.label}</StatusBadge></td>
              </tr>
            })}</tbody>
          </table>
        </div>
        <RecordPagination result={data} noun={selected.noun} onPage={page => setQuery({ ...query, page })} />
      </>}
    </>}
  </Card>
}

function InventoryMovementReport() {
  const [query, setQuery] = useState({ page: 0 })
  const [settled, setSettled] = useState(null)
  const [invalidRange, setInvalidRange] = useState(false)
  const current = settled?.query === query ? settled : null

  useEffect(() => {
    const controller = new AbortController()
    reportsClient.getMovements(query, { signal: controller.signal }).then(data => {
      if (controller.signal.aborted) return
      if (query.page > 0 && query.page >= data.totalPages) {
        setQuery(previous => previous === query ? { ...query, page: Math.max(0, data.totalPages - 1) } : previous)
      } else setSettled({ query, data })
    }).catch(error => {
      if (!controller.signal.aborted) setSettled({ query, error })
    })
    return () => controller.abort()
  }, [query])

  function applyFilters(event) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const fromDate = values.get('fromDate')
    const toDate = values.get('toDate')
    const reversed = Boolean(fromDate && toDate && fromDate > toDate)
    setInvalidRange(reversed)
    if (!reversed) setQuery({ page: 0, q: values.get('q').trim(), type: values.get('type'), fromDate, toDate })
  }

  const { data, error } = current ?? {}
  return <Card className="reports-breakdown" aria-labelledby="reports-movements">
    <h2 id="reports-movements">Lịch sử biến động kho</h2>
    <form className="reports-movement-filters" onSubmit={applyFilters}
      onReset={() => { setInvalidRange(false); setQuery({ page: 0 }) }}>
      <TextInput label="Sản phẩm / SKU" name="q" maxLength={200} />
      <div className="csm-field">
        <label htmlFor="reports-movement-type">Loại biến động</label>
        <select id="reports-movement-type" name="type">
          <option value="">Tất cả loại</option>
          {Object.entries(movementLabels).map(([type, label]) => <option key={type} value={type}>{label}</option>)}
        </select>
      </div>
      <TextInput label="Từ ngày" name="fromDate" type="date" min="0001-01-01" max="9999-12-31" />
      <TextInput label="Đến ngày" name="toDate" type="date" min="0001-01-01" max="9999-12-31"
        onChange={() => setInvalidRange(false)} error={invalidRange ? 'Ngày kết thúc phải từ ngày bắt đầu trở đi.' : undefined} />
      <div className="category-row-actions">
        <Button type="submit">Áp dụng bộ lọc</Button>
        <Button type="reset" variant="secondary">Xóa bộ lọc</Button>
      </div>
    </form>
    {!current && <LoadingState label="Đang tải lịch sử biến động kho…" />}
    {error && <ListError status={error.status} onRetry={() => setQuery({ ...query })}
      message={reportError(error.status, error.status === 400 ? 'Bộ lọc không hợp lệ.' : 'Không thể tải lịch sử biến động kho.')} />}
    {data && (data.items.length === 0
      ? <EmptyState title="Không có biến động kho được ghi nhận cho bộ lọc này" />
      : <>
        <div className="reports-table reports-stock-table reports-movements-table" role="region"
          aria-labelledby="reports-movements" tabIndex={0}>
          <table aria-labelledby="reports-movements">
            <thead><tr>{['Thời gian (Việt Nam)', 'SKU / Tên sản phẩm', 'Loại biến động', 'Số lượng thay đổi']
              .map(label => <th key={label} scope="col">{label}</th>)}</tr></thead>
            <tbody>{data.items.map((row, index) => <tr key={index}>
              <td><time dateTime={row.occurredAt}>{formatVietnameseDate(row.occurredAt, { withTime: true })}</time></td>
              <th scope="row"><span className="csm-muted">{row.sku}</span>{row.productName}</th>
              <td>{movementLabels[row.movementType]}</td>
              <td className={BigInt(row.quantityDelta) > 0n ? 'csm-quantity-positive' : BigInt(row.quantityDelta) < 0n ? 'csm-quantity-negative' : undefined}>{BigInt(row.quantityDelta) > 0n ? '+' : ''}{numbers.format(BigInt(row.quantityDelta))}</td>
            </tr>)}</tbody>
          </table>
        </div>
        <RecordPagination result={data} noun="biến động kho" onPage={page => setQuery({ ...query, page })} />
      </>)}
  </Card>
}

export function ReportsPage({ permissions = [], overviewAccess = true }) {
  const [tab, setTab] = useState('overview')
  const [request, setRequest] = useState({ phase: 'loading' })
  const [attempt, setAttempt] = useState(0)
  const canViewRevenue = permissions.includes('REPORT_REVENUE_READ') && permissions.includes('REPORT_SALES_READ')

  useEffect(() => {
    if (overviewAccess !== true) return undefined
    const controller = new AbortController()
    reportsClient.getOverview({ signal: controller.signal }).then(
      data => { if (!controller.signal.aborted) setRequest({ phase: 'ready', data }) },
      error => { if (!controller.signal.aborted) setRequest({ phase: 'error', status: error.status }) },
    )
    return () => controller.abort()
  }, [attempt, overviewAccess])

  const { phase, data, status } = overviewAccess === true ? request
    : overviewAccess === false ? { phase: 'error', status: 403 } : { phase: 'loading' }

  function retry() {
    setRequest({ phase: 'loading' })
    setAttempt(value => value + 1)
  }

  const activeTab = overviewAccess === false && canViewRevenue ? 'revenue' : tab
  const tabs = [...(overviewAccess === true ? [['overview','Tổng quan'],['inventory','Tồn kho'],['movements','Biến động kho']] : []),
    ...(canViewRevenue ? [['revenue','Doanh thu']] : [])]
  return <section className="reports-page">
    <PageHeader title="Báo cáo" description={overviewAccess === false && canViewRevenue
      ? 'Theo dõi doanh thu, số lượng bán và trả.' : 'Tổng hợp danh mục, sản phẩm và đối tác.'} />
    <div className="inventory-tabs" role="tablist" aria-label="Loại báo cáo">
      {tabs.map(([id, label]) => <button type="button" key={id} role="tab" aria-selected={activeTab === id}
        id={'report-tab-' + id} aria-controls={'report-panel-' + id} onClick={() => setTab(id)}>{label}</button>)}
    </div>
    <div hidden={activeTab !== 'overview'} role="tabpanel" id="report-panel-overview" aria-labelledby="report-tab-overview">
    {phase === 'loading' && (!canViewRevenue || overviewAccess === true) && <Card><LoadingState label="Đang tải báo cáo…" /></Card>}
    {phase === 'error' && !(status === 403 && canViewRevenue) && <Card><ListError status={status}
      onRetry={overviewAccess === true ? retry : undefined}
      message={reportError(status, 'Không thể tải báo cáo.')} /></Card>}
    {phase === 'ready' && <>
      <div className="reports-kpis" aria-label="Tổng số theo nhóm">
        {overviewKeys.map(key => <Card className="reports-kpi" key={key}>
          <h2>{labels[key]}</h2>
          <strong>{numbers.format(data[key].total)}</strong>
          <dl><div><dt>Đang hoạt động</dt><dd>{numbers.format(data[key].active)}</dd></div>
            <div><dt>Ngừng hoạt động</dt><dd>{numbers.format(data[key].inactive)}</dd></div></dl>
        </Card>)}
      </div>
      <Card className="reports-breakdown">
        <h2 id="reports-by-category">Sản phẩm theo danh mục</h2>
        {data.productsByCategory.length === 0 ? <EmptyState title="Chưa có danh mục" /> : <div className="reports-table">
          <table aria-labelledby="reports-by-category">
            <thead><tr><th scope="col">Danh mục</th><th scope="col">Tổng</th><th scope="col">Hoạt động</th><th scope="col">Ngừng</th></tr></thead>
            <tbody>{data.productsByCategory.map(row => <tr key={row.code}>
              <th scope="row">{row.name}<span className="csm-muted">{row.code}</span></th>
              <td>{numbers.format(row.products.total)}</td><td>{numbers.format(row.products.active)}</td>
              <td>{numbers.format(row.products.inactive)}</td>
            </tr>)}</tbody>
          </table>
        </div>}
      </Card>
    </>}
    </div>
    {overviewAccess === true && activeTab === 'inventory' && <section role="tabpanel" id="report-panel-inventory" aria-labelledby="report-tab-inventory"><InventoryReport /></section>}
    {overviewAccess === true && activeTab === 'movements' && <section role="tabpanel" id="report-panel-movements" aria-labelledby="report-tab-movements"><InventoryMovementReport /></section>}
    {canViewRevenue && activeTab === 'revenue' && <section role="tabpanel" id="report-panel-revenue" aria-labelledby="report-tab-revenue"><RevenueReportPanel /></section>}
  </section>
}
