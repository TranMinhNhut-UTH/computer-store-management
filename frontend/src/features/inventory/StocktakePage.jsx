import { RequiredMark } from '../../components/ui/TextInput.jsx'
import { SuccessNotice } from '../../components/ui/SuccessNotice.jsx'
import { useEffect, useState } from 'react'
import { stocktakeClient } from '../../api/stocktakes.js'
import { inventoryClient } from '../../api/inventory.js'
import { inventoryStatusVariant, SignedQuantity, readAllPages } from './InventoryDocumentUi.jsx'
import { Button } from '../../components/ui/Button.jsx'
import { Card } from '../../components/ui/Card.jsx'
import { EmptyState } from '../../components/ui/EmptyState.jsx'
import { ListError } from '../../components/ui/ListError.jsx'
import { LoadingState } from '../../components/ui/LoadingState.jsx'
import { PageHeader } from '../../components/ui/PageHeader.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'
import { StatusBadge } from '../../components/ui/StatusBadge.jsx'
import '../purchases/purchases.css'
import './inventory.css'

const statusLabel = { IN_PROGRESS: 'Đang kiểm kê', PENDING_APPROVAL: 'Chờ điều chỉnh', COMPLETED: 'Hoàn tất', CANCELLED: 'Đã hủy' }
const restrictionLabel = { WAITING_FOR_COUNT: 'Đang khóa · chờ đếm', WAITING_FOR_ADJUSTMENT: 'Đang khóa · chờ điều chỉnh', RELEASED: 'Đã mở khóa' }
const errorText = error => error?.status === 403 ? 'Tài khoản chưa được cấp quyền thao tác kiểm kê.'
  : error?.status === 409 ? 'Trạng thái chứng từ hoặc tồn kho đã thay đổi. Tải lại để tiếp tục.'
    : error?.status === 404 ? 'Không tìm thấy phiếu hoặc dữ liệu kho.' : 'Không thể tải hoặc lưu phiếu kiểm kê.'

export function StocktakePage({ permissions = [], client = stocktakeClient, inventoryApi = inventoryClient }) {
  const canRead = permissions.includes('STOCKTAKE_READ')
  const canStart = permissions.includes('STOCKTAKE_START')
  const canCount = permissions.includes('STOCKTAKE_COUNT')
  const [page, setPage] = useState(0)
  const [reload, setReload] = useState(0)
  const [list, setList] = useState(null)
  const [detail, setDetail] = useState(null)
  const [failure, setFailure] = useState(null)
  const [notice, setNotice] = useState('')
  const [creating, setCreating] = useState(false)
  const [documentNo, setDocumentNo] = useState('')
  const [notes, setNotes] = useState('')
  const [products, setProducts] = useState(null)
  const [productQuery, setProductQuery] = useState('')
  const [productIndex, setProductIndex] = useState(0)
  const [productAttempt, setProductAttempt] = useState(0)
  const [selected, setSelected] = useState([])
  const [saving, setSaving] = useState(false)
  const ready = list?.page === page && list?.reload === reload

  useEffect(() => {
    if (!canRead) return undefined
    const controller = new AbortController()
    client.list({ page, size: 20 }, { signal: controller.signal }).then(data => {
      if (!controller.signal.aborted) setList({ page, reload, data })
    }).catch(error => { if (!controller.signal.aborted) setList({ page, reload, error }) })
    return () => controller.abort()
  }, [canRead, client, page, reload])

  async function open(id) {
    setFailure(null); setDetail(null)
    try { setDetail(await client.detail(id)) } catch (error) { setFailure(error) }
  }

  useEffect(() => {
    if (!creating) return
    const controller = new AbortController()
    setProducts(null)
    async function load() {
      const [balances, headers] = await Promise.all([
        readAllPages((query, options) => inventoryApi.getBalances({ ...query, filter:'ALL' }, options), controller.signal),
        readAllPages((query, options) => client.list(query, options), controller.signal),
      ])
      const locked = new Set()
      for (const header of headers.filter(row => ['IN_PROGRESS','PENDING_APPROVAL'].includes(row.status))) {
        const doc = await client.detail(header.id, { signal:controller.signal })
        doc.items.filter(item => item.restrictionStatus !== 'RELEASED').forEach(item => locked.add(item.productId))
      }
      if (!controller.signal.aborted) setProducts({ items:balances.filter(row => !locked.has(row.productId)) })
    }
    load().catch(error => { if (!controller.signal.aborted) setProducts({ error }) })
    return () => controller.abort()
  }, [creating, inventoryApi, client, productAttempt])

  function beginCreate() {
    setCreating(true); setDetail(null); setFailure(null); setSelected([]); setDocumentNo(''); setNotes('')
    setProductQuery(''); setProductIndex(0)
  }
  const matchingProducts = products?.items?.filter(product => (product.sku + ' ' + product.productName).toLocaleLowerCase('vi').includes(productQuery.trim().toLocaleLowerCase('vi'))) ?? []
  const visibleProducts = matchingProducts.slice(productIndex * 20, (productIndex + 1) * 20)
  const selectedIds = selected.map(product => product.productId)

  async function submitStart(event) {
    event.preventDefault()
    if (saving || !selectedIds.length || !products?.items) return
    setSaving(true); setFailure(null)
    try {
      const created = await client.start({ stocktakeNo: documentNo, productIds: selectedIds, notes: notes || null })
      setDetail(created); setCreating(false); setNotice('Đã bắt đầu kiểm kê và ghi nhận tồn kho ban đầu.'); setReload(value => value + 1)
    } catch (error) { setFailure(error) } finally { setSaving(false) }
  }

  async function submitCount(event, item) {
    event.preventDefault(); setSaving(true); setFailure(null)
    const form = new FormData(event.currentTarget)
    try {
      setDetail(await client.count(detail.id, item.productId, String(form.get('countedQuantity'))))
      setNotice('Đã ghi nhận số lượng đếm.'); setReload(value => value + 1)
    } catch (error) { setFailure(error) } finally { setSaving(false) }
  }

  if (!canRead) return <section className="inventory-page"><PageHeader title="Kiểm kê" /><Card><ListError status={403} message={errorText({ status: 403 })} /></Card></section>
  const result = ready ? list.data : null
  return <section className="inventory-page stocktake-page">
    <PageHeader title="Kiểm kê" description="Ghi nhận tồn kho ban đầu, đếm thực tế và đối chiếu chênh lệch từng sản phẩm." actions={canStart && !creating && !detail && <Button onClick={beginCreate}>Bắt đầu kiểm kê</Button>} />
    <Card>
      {notice && <SuccessNotice>{notice}</SuccessNotice>}
      {failure && <ListError status={failure.status} message={errorText(failure)} onRetry={() => setReload(value => value + 1)} />}
      {!creating && !detail && <>
        {!ready && <LoadingState label="Đang tải phiếu kiểm kê…" />}
        {ready && list.error && <ListError status={list.error.status} message={errorText(list.error)}
          onRetry={() => setReload(value => value + 1)} />}
        {result?.items.length === 0 && <EmptyState title="Chưa có phiếu kiểm kê" description="Phiếu sẽ xuất hiện sau khi bắt đầu kiểm kê." />}
        {result?.items.length > 0 && <div className="inventory-table-region" role="region" aria-label="Phiếu kiểm kê" tabIndex={0}>
          <table className="inventory-table"><thead><tr><th>Số phiếu</th><th>Trạng thái</th><th>Người bắt đầu</th><th>Thời điểm</th><th></th></tr></thead>
            <tbody>{result.items.map(row => <tr key={row.id}><th scope="row">{row.stocktakeNo}</th>
              <td><StatusBadge variant={inventoryStatusVariant(row.status)}>{statusLabel[row.status] ?? row.status}</StatusBadge></td><td>{row.performedBy}</td>
              <td>{new Date(row.startedAt).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}</td>
              <td><Button variant="secondary" onClick={() => open(row.id)}>Chi tiết</Button></td></tr>)}</tbody></table>
        </div>}
        {result && <RecordPagination result={result} noun="phiếu kiểm kê" onPage={setPage} />}
      </>}
      {creating && <form className="purchase-line" onSubmit={submitStart}>
        <h2>Bắt đầu kiểm kê</h2>
        <label>Số phiếu<RequiredMark /><input required maxLength={40} placeholder="Ví dụ: KK-20261211-001" value={documentNo} onChange={event => setDocumentNo(event.target.value)} /></label>
        <label>Ghi chú<textarea maxLength={1000} value={notes} onChange={event => setNotes(event.target.value)} /></label>
        <h3>Chọn sản phẩm kiểm kê<RequiredMark /></h3>
        <p className="inventory-warning">Khi bắt đầu, các SKU đã chọn sẽ bị khóa giao dịch kho cho đến khi kiểm kê và chênh lệch được xử lý.</p>
        <label>Tìm theo SKU hoặc tên sản phẩm<input type="search" value={productQuery} onChange={event => { setProductQuery(event.target.value); setProductIndex(0) }} /></label>
        {!products && <LoadingState label="Đang tải sản phẩm đủ điều kiện…" />}
        {products?.error && <ListError status={products.error.status} message={errorText(products.error)} onRetry={() => setProductAttempt(value => value + 1)} />}
        {products?.items && <>
          <div className="stocktake-product-picker" role="group" aria-label="Sản phẩm đủ điều kiện">
            {visibleProducts.map(product => <label className="stocktake-product-option" key={product.productId}>
              <input type="checkbox" checked={selectedIds.includes(product.productId)} onChange={event => setSelected(previous =>
                event.target.checked ? [...previous, product] : previous.filter(row => row.productId !== product.productId))} />
              <span><strong>{product.sku}</strong> · {product.productName}<small className="inventory-secondary">Tồn hiện tại: {product.quantityOnHand}</small></span>
            </label>)}
            {!matchingProducts.length && <EmptyState title="Không có sản phẩm phù hợp để kiểm kê" />}
          </div>
          <RecordPagination result={{ page:productIndex,totalElements:matchingProducts.length,totalPages:Math.ceil(matchingProducts.length / 20) }} noun="sản phẩm đủ điều kiện" onPage={setProductIndex} />
        </>}
        <div className="inventory-selected"><strong>Đã chọn {selected.length} sản phẩm</strong>
          {selected.map(product => <Button key={product.productId} variant="secondary" type="button" onClick={() => setSelected(previous => previous.filter(row => row.productId !== product.productId))} aria-label={'Bỏ chọn ' + product.sku}>{product.sku} · {product.productName} ×</Button>)}
        </div>
        <footer><Button type="submit" loading={saving} disabled={!selected.length || !products?.items}>Bắt đầu kiểm kê</Button>
          <Button variant="secondary" disabled={saving} onClick={() => setCreating(false)}>Đóng</Button></footer>
      </form>}
      {detail && <div className="purchase-lines">
        <div className="inventory-document-heading"><h2>{detail.stocktakeNo}</h2>
          <StatusBadge variant={inventoryStatusVariant(detail.status)}>{statusLabel[detail.status]}</StatusBadge></div>
        <div className="inventory-document-actions"><Button variant="secondary" onClick={() => setDetail(null)}>Quay lại danh sách</Button></div>
        <dl className="inventory-document-grid">
          <div><dt>Người bắt đầu</dt><dd>{detail.performedBy}</dd></div>
          <div><dt>Bắt đầu lúc</dt><dd>{new Date(detail.startedAt).toLocaleString('vi-VN', { timeZone:'Asia/Ho_Chi_Minh' })}</dd></div>
          <div><dt>Ghi chú</dt><dd>{detail.notes || '—'}</dd></div>
        </dl>
        <div className="inventory-table-region" role="region" aria-label="Dòng kiểm kê" tabIndex={0}>
          <table className="inventory-table"><thead><tr><th>SKU / sản phẩm</th><th>Tồn lúc kiểm kê</th><th>Đếm thực tế</th><th>Chênh lệch</th><th>Trạng thái SKU</th><th></th></tr></thead>
            <tbody>{detail.items.map(item => <tr key={item.id}><th scope="row">{item.sku}<span className="inventory-secondary">{item.productName}</span></th>
              <td>{item.systemQuantity}</td><td>{item.countedQuantity ?? '—'}</td><td><SignedQuantity value={item.variance} /></td>
              <td>{restrictionLabel[item.restrictionStatus]}</td><td>{canCount && detail.status === 'IN_PROGRESS' && item.countedQuantity === null
                && <form className="purchase-actions" onSubmit={event => submitCount(event, item)}>
                  <label htmlFor={`count-${item.id}`}>Số lượng đếm cho {item.sku}<RequiredMark /></label>
                  <input id={`count-${item.id}`} name="countedQuantity" inputMode="numeric" pattern="0|[1-9][0-9]{0,18}" required />
                  <Button type="submit" loading={saving}>Ghi số đếm</Button>
                </form>}</td></tr>)}</tbody></table>
        </div>
        {detail.status === 'PENDING_APPROVAL' && <p className="inventory-warning">SKU có chênh lệch vẫn bị khóa cho đến khi phiếu điều chỉnh được xử lý.</p>}
      </div>}
    </Card>
  </section>
}
