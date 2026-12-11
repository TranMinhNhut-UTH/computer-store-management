import { RequiredMark } from '../../components/ui/TextInput.jsx'
import { DocumentCode } from '../../components/ui/DocumentCode.jsx'
import { formatVnd } from '../../format/display.js'
import { SuccessNotice } from '../../components/ui/SuccessNotice.jsx'
import { RefundPanel } from '../payments/RefundPanel.jsx'
import { useRef, useState } from 'react'
import { salesReturnsClient } from '../../api/salesReturns.js'
import { Button } from '../../components/ui/Button.jsx'
import { StatusBadge } from '../../components/ui/StatusBadge.jsx'
import { formatVietnameseDate } from '../../format/vietnameseDate.js'

const returnStatus = { DRAFT: 'Nháp', CONFIRMED: 'Đã xác nhận', CANCELLED: 'Đã hủy' }
const initialLine = { salesOrderItemId: '', quantity: '1', restockQuantity: '1' }

function errorText(error) {
  switch (error?.status) {
    case 400: return 'Dữ liệu phiếu trả hàng chưa hợp lệ.'
    case 401: return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'
    case 403: return 'Tài khoản hiện không có quyền hoặc phiếu nằm ngoài phạm vi của bạn.'
    case 404: return 'Không tìm thấy đơn bán hoặc phiếu trả hàng.'
    case 409: return 'Đơn chưa đủ điều kiện, hết hạn trả hàng hoặc số lượng trả vượt khả dụng.'
    case 0: return 'Không thể kết nối đến máy chủ.'
    default: return 'Chưa thể xử lý yêu cầu. Vui lòng thử lại.'
  }
}

export function SalesReturnsPanel({ order, permissions = [], client = salesReturnsClient, onTransition }) {
  const [expanded, setExpanded] = useState(false)
  const [entries, setEntries] = useState(null)
  const [selected, setSelected] = useState(null)
  const [mode, setMode] = useState('list')
  const [reason, setReason] = useState('')
  const [cancelReason, setCancelReason] = useState('')
  const [line, setLine] = useState(initialLine)
  const [editingItemId, setEditingItemId] = useState(null)
  const [loading, setLoading] = useState(false)
  const [failure, setFailure] = useState(null)
  const [notice, setNotice] = useState('')
  const writeLock = useRef(false)
  const can = action => permissions.includes(`RETURN_${action}`)
  const canUpdate = can('UPDATE') && selected?.allowedActions.includes('RETURN_UPDATE')

  async function open() {
    setExpanded(true)
    if (entries) return
    setLoading(true); setFailure(null)
    try { setEntries(await client.list(order.id)) }
    catch (error) { setFailure(error) }
    finally { setLoading(false) }
  }

  function apply(updated, message) {
    setSelected(updated)
    setEntries(current => [updated, ...(current ?? []).filter(item => item.id !== updated.id)])
    setMode('detail')
    setNotice(message)
    setFailure(null)
  }

  async function save(event) {
    event.preventDefault()
    if (writeLock.current) return
    writeLock.current = true; setLoading(true); setFailure(null); setNotice('')
    try {
      if (mode === 'create') {
        apply(await client.create(order.id, { reason }), 'Đã tạo phiếu trả hàng nháp.')
      } else if (mode === 'add-item' || mode === 'edit-item') {
        const values = {
          salesOrderItemId: line.salesOrderItemId,
          quantity: line.quantity,
          restockQuantity: line.restockQuantity,
        }
        const updated = mode === 'add-item'
          ? await client.addItem(order.id, selected.id, values)
          : await client.updateItem(order.id, selected.id, editingItemId, values)
        apply(updated, mode === 'add-item' ? 'Đã thêm dòng trả hàng.' : 'Đã cập nhật dòng trả hàng.')
      } else if (mode === 'edit-reason') {
        apply(await client.update(order.id, selected.id, { reason }), 'Đã cập nhật lý do trả hàng.')
      } else if (mode === 'cancel') {
        apply(await client.cancel(order.id, selected.id, cancelReason), 'Đã hủy phiếu trả hàng.')
      }
    } catch (error) { setFailure(error) }
    finally { writeLock.current = false; setLoading(false) }
  }

  async function removeItem(item) {
    if (writeLock.current) return
    writeLock.current = true; setLoading(true); setFailure(null); setNotice('')
    try {
      apply(await client.deleteItem(order.id, selected.id, item.id), 'Đã xóa dòng trả hàng.')
    } catch (error) { setFailure(error) }
    finally { writeLock.current = false; setLoading(false) }
  }

  async function confirm() {
    if (writeLock.current) return
    writeLock.current = true; setLoading(true); setFailure(null); setNotice('')
    try {
      apply(await client.confirm(order.id, selected.id), 'Đã xác nhận trả hàng, hoàn tiền và ghi nhận nhập kho.')
      onTransition?.()
    } catch (error) { setFailure(error) }
    finally { writeLock.current = false; setLoading(false) }
  }

  function beginEdit(item) {
    setLine({
      salesOrderItemId: item.salesOrderItemId,
      quantity: item.quantity,
      restockQuantity: item.restockQuantity,
    })
    setEditingItemId(item.id)
    setFailure(null); setMode('edit-item')
  }

  return <section className="sales-returns">
    {can('READ') && <Button variant="secondary" disabled={loading} onClick={() => {
      if (expanded) setExpanded(false)
      else open()
    }}>
      {expanded ? 'Ẩn phiếu trả hàng' : 'Phiếu trả hàng'}
    </Button>}
    {expanded && <>
      {notice && <p role="status" className="message message-success">{notice}</p>}
      {failure && <p role="alert" className="message message-error">{errorText(failure)}</p>}
      {loading && <p className="csm-muted" role="status">Đang xử lý phiếu trả hàng…</p>}
      {entries && mode === 'list' && <>
        <h3>Phiếu trả hàng</h3>
        {entries.length === 0 ? <p className="csm-muted">Chưa có phiếu trả hàng.</p>
          : <ul className="sales-return-list">{entries.map(item => <li key={item.id}>
            <Button variant="ghost" disabled={loading} onClick={() => {
              setSelected(item); setMode('detail'); setFailure(null); setNotice('')
            }}>{item.returnNo} · {returnStatus[item.status] ?? item.status}</Button>
            <span>{item.totalRefundAmount} VND</span>
          </li>)}</ul>}
        {can('CREATE') && order.status === 'COMPLETED' && <Button disabled={loading} onClick={() => {
          setReason(''); setFailure(null); setNotice(''); setMode('create')
        }}>Tạo phiếu trả hàng</Button>}
      </>}
      {mode === 'create' && <form onSubmit={save}>
        <label className="csm-field">Lý do trả hàng<RequiredMark />
          <textarea required maxLength={500} value={reason} disabled={loading}
            onChange={event => setReason(event.target.value)} />
        </label>
        <p className="csm-muted">Đơn phải hoàn tất, đã thanh toán đủ và còn trong thời hạn trả hàng.</p>
        <footer><Button type="button" variant="secondary" disabled={loading} onClick={() => setMode('list')}>Quay lại</Button>
          <Button type="submit" loading={loading}>Tạo phiếu nháp</Button></footer>
      </form>}
      {selected && mode === 'detail' && <>
        <h3><DocumentCode value={selected.returnNo}/> <StatusBadge variant={selected.status === 'CONFIRMED' ? 'success'
          : selected.status === 'CANCELLED' ? 'error' : 'warning'}>
          {returnStatus[selected.status] ?? selected.status}
        </StatusBadge></h3>
        <dl><div><dt>Lý do</dt><dd>{selected.reason}</dd></div>
          <div><dt>Tổng hoàn</dt><dd>{formatVnd(selected.totalRefundAmount)}</dd></div>
          <div><dt>Người lập</dt><dd>{selected.createdBy}</dd></div>
          <div><dt>Ngày tạo</dt><dd><time dateTime={selected.createdAt}>
            {formatVietnameseDate(selected.createdAt, { withTime: true })}
          </time></dd></div>
          {selected.confirmedBy && <div><dt>Người xác nhận</dt><dd>{selected.confirmedBy}</dd></div>}
          {selected.confirmedAt && <div><dt>Ngày xác nhận</dt><dd><time dateTime={selected.confirmedAt}>
            {formatVietnameseDate(selected.confirmedAt, { withTime: true })}
          </time></dd></div>}
          {selected.cancelReason && <div><dt>Lý do hủy</dt><dd>{selected.cancelReason}</dd></div>}
        </dl>
        <div className="sales-lines"><h4>Dòng trả hàng</h4>
          {selected.items.length === 0 ? <p className="csm-muted">Chưa có dòng trả hàng.</p>
            : selected.items.map(item => <div className="sales-line" key={item.id}>
              <strong>{item.sku} — {item.productName}</strong>
              <span>Trả {item.quantity} / đã bán {item.soldQuantity}; đã trả trước {item.previouslyReturnedQuantity}</span>
              <span>Hoàn {item.lineRefundAmount} VND · nhập kho {item.restockQuantity}</span>
              {selected.status === 'DRAFT' && canUpdate && <div className="sales-actions">
                <Button variant="secondary" disabled={loading} onClick={() => beginEdit(item)}>Sửa dòng</Button>
                <Button variant="secondary" disabled={loading} onClick={() => removeItem(item)}>Xóa dòng</Button>
              </div>}
            </div>)}
        </div>
        {selected.status === 'DRAFT' && canUpdate && <Button variant="secondary" disabled={loading} onClick={() => {
          setLine({ ...initialLine, salesOrderItemId: order.items[0]?.id ?? '' })
          setEditingItemId(null); setFailure(null); setMode('add-item')
        }}>Thêm dòng trả hàng</Button>}
        {selected.status === 'DRAFT' && canUpdate && <Button variant="secondary" disabled={loading} onClick={() => {
          setReason(selected.reason); setFailure(null); setMode('edit-reason')
        }}>Sửa lý do trả hàng</Button>}
        {selected.status === 'DRAFT' && can('CONFIRM')
          && selected.allowedActions.includes('RETURN_CONFIRM') && <div className="sales-return-confirm">
            <p className="csm-muted">Xác nhận sẽ hoàn tiền theo dữ liệu thanh toán và chỉ nhập kho số lượng được chọn.</p>
            <Button disabled={loading || selected.items.length === 0} onClick={confirm}>Xác nhận trả hàng</Button>
          </div>}
        {selected.status === 'DRAFT' && can('CANCEL')
          && selected.allowedActions.includes('RETURN_CANCEL') && <Button variant="secondary" disabled={loading}
            onClick={() => { setCancelReason(''); setFailure(null); setMode('cancel') }}>Hủy phiếu nháp</Button>}
        <RefundPanel orderId={order.id} returnId={selected.id} permissions={permissions} refreshKey={selected.status} />
        <Button variant="ghost" disabled={loading} onClick={() => setMode('list')}>Quay lại danh sách</Button>
      </>}
      {(mode === 'add-item' || mode === 'edit-item') && <form onSubmit={save}>
        <label className="csm-field">Dòng hàng gốc
          <select required disabled={loading || mode === 'edit-item'} value={line.salesOrderItemId}
            onChange={event => setLine({ ...line, salesOrderItemId: event.target.value })}>
            <option value="">Chọn dòng hàng</option>{order.items.map(item => <option key={item.id} value={item.id}>
              {item.sku} — {item.productName} (đã bán {item.quantity})
            </option>)}
          </select>
        </label>
        <label className="csm-field">Số lượng trả<RequiredMark />
          <input required inputMode="numeric" value={line.quantity} disabled={loading}
            onChange={event => setLine({ ...line, quantity: event.target.value })} />
        </label>
        <label className="csm-field">Số lượng nhập kho<RequiredMark />
          <input required inputMode="numeric" value={line.restockQuantity} disabled={loading}
            onChange={event => setLine({ ...line, restockQuantity: event.target.value })} />
        </label>
        <p className="csm-muted">Giá hoàn được lấy từ giá đã chốt trên dòng đơn bán; số lượng nhập kho không vượt số lượng trả.</p>
        <footer><Button type="button" variant="secondary" disabled={loading} onClick={() => setMode('detail')}>Quay lại</Button>
          <Button type="submit" loading={loading} disabled={!line.salesOrderItemId}>Lưu dòng</Button></footer>
      </form>}
      {mode === 'edit-reason' && <form onSubmit={save}>
        <label className="csm-field">Lý do trả hàng<RequiredMark />
          <textarea required maxLength={500} value={reason} disabled={loading}
            onChange={event => setReason(event.target.value)} />
        </label>
        <footer><Button type="button" variant="secondary" disabled={loading} onClick={() => setMode('detail')}>Quay lại</Button>
          <Button type="submit" loading={loading}>Lưu lý do</Button></footer>
      </form>}
      {mode === 'cancel' && <form onSubmit={save}>
        <label className="csm-field">Lý do hủy phiếu<RequiredMark />
          <textarea required maxLength={500} value={cancelReason} disabled={loading}
            onChange={event => setCancelReason(event.target.value)} />
        </label>
        <footer><Button type="button" variant="secondary" disabled={loading} onClick={() => setMode('detail')}>Quay lại</Button>
          <Button type="submit" loading={loading}>Xác nhận hủy phiếu</Button></footer>
      </form>}
    </>}
  </section>
}
