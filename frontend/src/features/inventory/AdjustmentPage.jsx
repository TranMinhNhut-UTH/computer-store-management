import { inventoryStatusVariant, SignedQuantity, readAllPages } from './InventoryDocumentUi.jsx'
import { RequiredMark } from '../../components/ui/TextInput.jsx'
import { SuccessNotice } from '../../components/ui/SuccessNotice.jsx'
import { useEffect, useState } from 'react'
import { adjustmentClient } from '../../api/adjustments.js'
import { stocktakeClient } from '../../api/stocktakes.js'
import { Button } from '../../components/ui/Button.jsx'
import { Card } from '../../components/ui/Card.jsx'
import { EmptyState } from '../../components/ui/EmptyState.jsx'
import { ListError } from '../../components/ui/ListError.jsx'
import { LoadingState } from '../../components/ui/LoadingState.jsx'
import { PageHeader } from '../../components/ui/PageHeader.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'
import { StatusBadge } from '../../components/ui/StatusBadge.jsx'
import './inventory.css'

const labels = { PENDING: 'Chờ duyệt', APPROVED: 'Đã duyệt', REJECTED: 'Từ chối', CANCELLED: 'Đã hủy' }
const errorText = error => error?.status === 403 ? 'Tài khoản chưa được cấp quyền đề xuất hoặc duyệt điều chỉnh.'
  : error?.status === 409 ? 'Trạng thái hoặc số dư đã thay đổi. Tải lại chứng từ.'
    : error?.status === 404 ? 'Không tìm thấy phiếu điều chỉnh.' : 'Không thể tải hoặc lưu phiếu điều chỉnh.'

export function AdjustmentPage({ permissions = [], currentUserId, client = adjustmentClient, stocktakesApi = stocktakeClient }) {
  const canRead = permissions.includes('ADJUSTMENT_READ')
  const canPropose = permissions.includes('ADJUSTMENT_PROPOSE')
  const canApprove = permissions.includes('ADJUSTMENT_APPROVE')
  const canReject = permissions.includes('ADJUSTMENT_REJECT')
  const canCancel = permissions.includes('ADJUSTMENT_CANCEL')
  const [decision, setDecision] = useState(null)
  const [decisionReason, setDecisionReason] = useState('')
  const [recountNo, setRecountNo] = useState('')
  const [page, setPage] = useState(0)
  const [reload, setReload] = useState(0)
  const [list, setList] = useState(null)
  const [selected, setSelected] = useState(null)
  const [stocktakes, setStocktakes] = useState(null)
  const [stocktakeId, setStocktakeId] = useState('')
  const [adjustmentNo, setAdjustmentNo] = useState('')
  const [reason, setReason] = useState('')
  const [failure, setFailure] = useState(null)
  const [notice, setNotice] = useState('')
  const [saving, setSaving] = useState(false)
  const [creating, setCreating] = useState(false)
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
    setDecision(null)
    setFailure(null); setSelected(null)
    try { setSelected(await client.detail(id)) } catch (error) { setFailure(error) }
  }

  useEffect(() => {
    if (!creating) return
    const controller = new AbortController()
    setStocktakes(null); setStocktakeId('')
    async function load() {
      const [headers, proposals] = await Promise.all([
        readAllPages((query, options) => stocktakesApi.list(query, options), controller.signal),
        readAllPages((query, options) => client.list(query, options), controller.signal),
      ])
      const blocked = new Set(proposals.filter(row => row.status !== 'CANCELLED').map(row => row.stocktakeId))
      const eligible = []
      for (const header of headers.filter(row => row.status === 'PENDING_APPROVAL' && !blocked.has(row.id))) {
        const doc = await stocktakesApi.detail(header.id, { signal:controller.signal })
        if (doc.status === 'PENDING_APPROVAL' && doc.items.length && doc.items.every(item => item.countedQuantity !== null)
            && doc.items.some(item => item.variance !== null && BigInt(item.variance) !== 0n)) eligible.push(doc)
      }
      if (!controller.signal.aborted) setStocktakes({ items:eligible })
    }
    load().catch(error => { if (!controller.signal.aborted) setStocktakes({ error }) })
    return () => controller.abort()
  }, [creating, reload, stocktakesApi, client])

  function beginProposal() {
    setFailure(null); setStocktakes(null); setStocktakeId(''); setAdjustmentNo(''); setReason(''); setCreating(true)
  }

  async function propose(event) {
    event.preventDefault()
    if (saving || !stocktakes?.items?.some(item => item.id === stocktakeId)) return
    setSaving(true); setFailure(null)
    try {
      setSelected(await client.propose(stocktakeId, { adjustmentNo, reason }))
      setCreating(false); setNotice('Đã tạo phiếu điều chỉnh; tồn kho chưa thay đổi.'); setReload(value => value + 1)
    } catch (error) { setFailure(error); if (error.status === 409) setReload(value => value + 1) } finally { setSaving(false) }
  }

  async function approve() {
    if (!selected || saving) return
    setSaving(true); setFailure(null)
    try {
      setSelected(await client.approve(selected.id)); setNotice('Đã duyệt và cập nhật tồn kho.'); setReload(value => value + 1)
    } catch (error) { setFailure(error) } finally { setSaving(false) }
  }

  function beginDecision(action) {
    setDecisionReason('')
    setRecountNo('')
    setDecision(action)
  }

  async function submitDecision(event) {
    event.preventDefault()
    if (!selected || saving || !decisionReason.trim()) return
    const values = { reason: decisionReason.trim() }
    if (decision === 'reject' && selected.stocktakeId) values.recountStocktakeNo = recountNo.trim()
    setSaving(true)
    setFailure(null)
    try {
      setSelected(await client[decision](selected.id, values))
      setDecision(null)
      setNotice(decision === 'reject' ? 'Đã từ chối phiếu điều chỉnh.' : 'Đã hủy phiếu điều chỉnh.')
      setReload(value => value + 1)
    } catch (error) {
      setFailure(error)
    } finally {
      setSaving(false)
    }
  }

  if (!canRead) return <section className="inventory-page"><PageHeader title="Điều chỉnh tồn kho" /><Card><ListError status={403} message={errorText({ status: 403 })} /></Card></section>
  const result = ready ? list.data : null
  const candidates = stocktakes?.items
  const preview = candidates?.find(item => item.id === stocktakeId)
  return <section className="inventory-page adjustment-page">
    <PageHeader title="Điều chỉnh tồn kho" description="Phiếu chỉ cập nhật tồn kho sau khi được người quản lý khác duyệt." actions={canPropose && !creating && !selected && <Button onClick={beginProposal}>Tạo phiếu điều chỉnh</Button>} />
    <Card>
      {notice && <SuccessNotice>{notice}</SuccessNotice>}
      {failure && <ListError status={failure.status} message={errorText(failure)} onRetry={() => setReload(value => value + 1)} />}
      {!creating && !selected && <>
        {!ready && <LoadingState label="Đang tải phiếu điều chỉnh…" />}
        {ready && list.error && <ListError status={list.error.status} message={errorText(list.error)}
          onRetry={() => setReload(value => value + 1)} />}
        {result?.items.length === 0 && <EmptyState title="Chưa có phiếu điều chỉnh" description="Tạo phiếu từ chênh lệch đã ghi nhận khi kiểm kê." />}
        {result?.items.length > 0 && <div className="inventory-table-region" role="region" aria-label="Phiếu điều chỉnh" tabIndex={0}>
          <table className="inventory-table"><thead><tr><th>Số phiếu</th><th>Trạng thái</th><th>Lý do</th><th>Người đề xuất</th><th>Thời điểm</th><th></th></tr></thead>
            <tbody>{result.items.map(row => <tr key={row.id}><th scope="row">{row.adjustmentNo}</th>
              <td><StatusBadge variant={inventoryStatusVariant(row.status)}>{labels[row.status] ?? row.status}</StatusBadge></td><td>{row.reason}</td><td>{row.proposedBy}</td>
              <td>{new Date(row.proposedAt).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}</td>
              <td><Button variant="secondary" onClick={() => open(row.id)}>Chi tiết</Button></td></tr>)}</tbody></table>
        </div>}
        {result && <RecordPagination result={result} noun="phiếu điều chỉnh" onPage={setPage} />}
      </>}
      {creating && <form className="purchase-line" onSubmit={propose}>
        <h2>Tạo phiếu điều chỉnh từ kiểm kê</h2>
        <label>Phiếu kiểm kê<RequiredMark /><select required value={stocktakeId} onChange={event => setStocktakeId(event.target.value)}>
          <option value="">Chọn phiếu đang chờ xử lý</option>
          {candidates?.map(row => <option key={row.id} value={row.id}>{row.stocktakeNo}</option>)}
        </select></label>
        {!stocktakes && <LoadingState label="Đang tải phiếu kiểm kê…" />}
        {stocktakes?.error && <ListError status={stocktakes.error.status} message={errorText(stocktakes.error)}
          onRetry={() => { setStocktakes(null); setReload(value => value + 1) }} />}
        {candidates && <p className="csm-muted">{candidates.length} phiếu kiểm kê đủ điều kiện tại lần tải này.</p>}
        {candidates?.length === 0 && <EmptyState title="Không có phiếu kiểm kê đủ điều kiện" description="Cần đếm đủ các dòng, có chênh lệch và chưa có đề xuất đang xử lý. Phiếu có đề xuất đã hủy có thể đề xuất lại." />}
        {preview && <div className="inventory-table-region" role="region" aria-label="Xem trước điều chỉnh" tabIndex={0}>
          <table className="inventory-table"><thead><tr><th>SKU / sản phẩm</th><th>Tồn lúc kiểm kê</th><th>Đếm thực tế</th><th>Số lượng điều chỉnh</th></tr></thead>
            <tbody>{preview.items.filter(item => item.variance !== null && BigInt(item.variance) !== 0n).map(item => <tr key={item.id}><th scope="row">{item.sku}<span className="inventory-secondary">{item.productName}</span></th><td>{item.systemQuantity}</td><td>{item.countedQuantity}</td><td><SignedQuantity value={item.variance} /></td></tr>)}</tbody></table>
        </div>}
        <label>Số phiếu<RequiredMark /><input required maxLength={40} placeholder="Ví dụ: DC-20261211-001" value={adjustmentNo} onChange={event => setAdjustmentNo(event.target.value)} /></label>
        <label>Lý do<RequiredMark /><input required maxLength={500} value={reason} onChange={event => setReason(event.target.value)} /></label>
        <p>Số lượng điều chỉnh là chênh lệch giữa số đếm và tồn kho lúc kiểm kê.</p>
        <footer><Button type="submit" loading={saving} disabled={!preview}>Tạo phiếu điều chỉnh</Button>
          <Button variant="secondary" disabled={saving} onClick={() => setCreating(false)}>Đóng</Button></footer>
      </form>}
      {selected && <div className="purchase-lines">
        <div className="inventory-document-heading"><h2>{selected.adjustmentNo}</h2>
          <StatusBadge variant={inventoryStatusVariant(selected.status)}>{labels[selected.status]}</StatusBadge></div>
        <div className="inventory-document-actions"><Button variant="secondary" disabled={saving} onClick={() => setSelected(null)}>Quay lại danh sách</Button></div>
        <dl className="inventory-document-grid">
          <div><dt>Lý do</dt><dd>{selected.reason}</dd></div>
          <div><dt>Người đề xuất</dt><dd>{selected.proposedBy}</dd></div>
          <div><dt>Phiếu kiểm kê</dt><dd>{selected.stocktakeNo ?? '—'}</dd></div>
        </dl>
        {selected.rejectionReason && <div className="inventory-decision-warning"><strong>Lý do từ chối</strong><p>{selected.rejectionReason}</p></div>}
        {selected.recountStocktakeNo && <div className="inventory-warning"><strong>Phiếu kiểm kê lại: {selected.recountStocktakeNo}</strong><p>Tiếp tục ghi số đếm tại trang Kiểm kê; dùng mã phiếu này để tìm đúng chứng từ.</p></div>}
        {selected.cancellationReason && <div className="inventory-decision-warning"><strong>Lý do hủy</strong><p>{selected.cancellationReason}</p></div>}
        <div className="inventory-table-region" role="region" aria-label="Dòng điều chỉnh" tabIndex={0}>
          <table className="inventory-table"><thead><tr><th>SKU / sản phẩm</th><th>Số lượng điều chỉnh</th></tr></thead>
            <tbody>{selected.items.map(item => <tr key={item.id}><th scope="row">{item.sku}<span className="inventory-secondary">{item.productName}</span></th><td><SignedQuantity value={item.quantityDelta} /></td></tr>)}</tbody></table>
        </div>
        <div className="inventory-document-actions">
        {!decision && canApprove && selected.status === 'PENDING' && selected.proposedById !== currentUserId
          && <Button loading={saving} onClick={approve}>Duyệt và ghi nhận tồn kho</Button>}
        {!decision && canReject && selected.status === 'PENDING' && selected.proposedById !== currentUserId
          && <Button variant="secondary" disabled={saving} onClick={() => beginDecision('reject')}>Từ chối</Button>}
        {!decision && canCancel && selected.status === 'PENDING' && selected.proposedById === currentUserId
          && <Button variant="secondary" disabled={saving} onClick={() => beginDecision('cancel')}>Hủy đề xuất</Button>}
        </div>
        {decision && <form className="purchase-line" onSubmit={submitDecision}>
          <label>Lý do<RequiredMark /> <input required maxLength={500} value={decisionReason}
            onChange={event => setDecisionReason(event.target.value)} /></label>
          {decision === 'reject' && selected.stocktakeId && <label>Số phiếu kiểm kê lại<RequiredMark />
            <input required maxLength={40} placeholder="Ví dụ: KK-20261211-002" value={recountNo} onChange={event => setRecountNo(event.target.value)} />
          </label>}
          <footer>
            <Button type="submit" loading={saving}>{decision === 'reject' ? 'Xác nhận từ chối' : 'Xác nhận hủy'}</Button>
            <Button variant="secondary" disabled={saving} onClick={() => setDecision(null)}>Quay lại</Button>
          </footer>
        </form>}
      </div>}
    </Card>
  </section>
}
