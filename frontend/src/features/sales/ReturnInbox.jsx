import { useEffect, useId, useState } from 'react'
import { createApiTransport, validateListPage } from '../../api/client.js'
import { DocumentCode } from '../../components/ui/DocumentCode.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'
import { Button } from '../../components/ui/Button.jsx'
import { StatusBadge } from '../../components/ui/StatusBadge.jsx'
import { formatVnd } from '../../format/display.js'
import { formatVietnameseDate } from '../../format/vietnameseDate.js'
const defaultRequest = (...args) => createApiTransport()(...args)
const labels = { DRAFT:'Chờ xác nhận', CONFIRMED:'Đã xác nhận', CANCELLED:'Đã hủy' }
export function ReturnInbox({ permissions, onOpen, refreshKey, request = defaultRequest }) {
  const id = useId()
  const [open,setOpen] = useState(false)
  const [query,setQuery] = useState({ status:'DRAFT',page:0 })
  const [state,setState] = useState(null)
  const [attempt,retry] = useState(0)
  const allowed = permissions.includes('RETURN_READ') && permissions.includes('RETURN_CONFIRM')
  const current = state?.query === query && state.attempt === attempt && state.refreshKey === refreshKey ? state : null
  useEffect(() => {
    if (!open || !allowed) return
    const controller = new AbortController()
    const options = { signal:controller.signal }
    const path = values => '/api/v1/returns?' + new URLSearchParams(values)
    const work = async () => {
      const data = await request(path({ ...query,size:20 }),options)
      validateListPage(data,query.page,20)
      const pending = query.status === 'DRAFT' ? data : await request(path({ status:'DRAFT',page:0,size:1 }),options)
      if (query.status !== 'DRAFT') validateListPage(pending,0,1)
      if (controller.signal.aborted) return
      if (query.page > 0 && query.page >= data.totalPages) setQuery({ ...query,page:Math.max(0,data.totalPages-1) })
      else setState({ query,attempt,refreshKey,data,pending:pending.totalElements })
    }
    work().catch(error => { if (!controller.signal.aborted) setState({ query,attempt,refreshKey,error }) })
    return () => controller.abort()
  },[open,allowed,query,attempt,refreshKey,request])
  if (!allowed) return null
  return <section className="return-inbox" aria-label="Tra cứu phiếu trả hàng">
    <button type="button" className="return-inbox-toggle" aria-expanded={open} aria-controls={id} onClick={() => setOpen(!open)}>
      <span className="return-inbox-icon" aria-hidden="true">↩</span>
      <span><strong>Phiếu trả hàng chờ xác nhận</strong><small>Xem phiếu cần xử lý và mở nhanh đơn bán gốc.</small></span>
      {open && current?.pending != null && <span className="return-inbox-count" aria-label="Số phiếu chờ xác nhận">{current.pending}</span>}
      <span className="return-inbox-chevron" aria-hidden="true">{open ? '⌃' : '⌄'}</span>
    </button>
    {open && <div id={id} className="return-inbox-content">
      <label className="csm-field">Trạng thái phiếu trả<select value={query.status} onChange={event => setQuery({ status:event.target.value,page:0 })}>
        <option value="DRAFT">Chờ xác nhận</option><option value="CONFIRMED">Đã xác nhận</option><option value="CANCELLED">Đã hủy</option><option value="">Tất cả</option>
      </select></label>
      {!current ? <p role="status">Đang tải phiếu trả…</p> : current.error ? <p role="alert">Không tải được phiếu trả. <Button onClick={() => retry(value=>value+1)}>Thử lại</Button></p> : <>
        {current.data.items.length === 0 ? <p className="csm-muted">{query.status === 'DRAFT' ? 'Không có phiếu trả hàng chờ xác nhận.' : 'Không có phiếu trả phù hợp.'}</p> : <div className="sales-table-region" role="region" aria-label="Danh sách phiếu trả" tabIndex={0}><table className="sales-item-table">
          <thead><tr><th>Mã phiếu</th><th>Đơn bán gốc</th><th>Người lập</th><th>Trạng thái</th><th>Ngày tạo</th><th>Thao tác</th></tr></thead>
          <tbody>{current.data.items.map(row => <tr key={row.id}>
            <th scope="row"><DocumentCode value={row.returnNo} /></th><td><DocumentCode value={row.orderNo} /></td><td>{row.createdBy}</td>
            <td><StatusBadge variant={row.status === 'CONFIRMED' ? 'success' : row.status === 'CANCELLED' ? 'error' : 'warning'}>{labels[row.status] ?? row.status}</StatusBadge></td>
            <td>{row.createdAt && <time dateTime={row.createdAt}>{formatVietnameseDate(row.createdAt,{withTime:true})}</time>}{row.totalRefundAmount != null && <small>{formatVnd(row.totalRefundAmount)}</small>}</td>
            <td><Button variant="secondary" onClick={() => onOpen(row.orderId,row.id)}>Mở đơn</Button></td>
          </tr>)}</tbody></table></div>}
        <RecordPagination result={current.data} noun="phiếu trả" onPage={page => setQuery({ ...query,page })} />
      </>}
    </div>}
  </section>
}
