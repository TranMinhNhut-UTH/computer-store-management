import { DocumentCode } from '../../components/ui/DocumentCode.jsx'
import { formatVnd } from '../../format/display.js'
import { useEffect, useState } from 'react'
import { refundClient } from '../../api/refunds.js'
import { paymentMethods } from '../../api/payments.js'
import { formatVietnameseDate } from '../../format/vietnameseDate.js'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'
import { Button } from '../../components/ui/Button.jsx'
export function RefundPanel({ permissions = [], ...props }) {
  return permissions.includes('REFUND_READ') ? <RefundHistory key={`${props.orderId}:${props.returnId ?? ''}`} {...props} /> : null
}
function RefundHistory({ orderId, returnId = null, client = refundClient, refreshKey = 0 }) {
  const [page, setPage] = useState(0); const [state, setState] = useState({ loading: true }); const [retry, setRetry] = useState(0)
  useEffect(() => {
    const controller = new AbortController(); setState({ loading: true })
    client.history(orderId, returnId, { page }, { signal: controller.signal }).then(data => {
      if (controller.signal.aborted) return
      if (page > 0 && page >= data.totalPages) setPage(Math.max(0, data.totalPages - 1))
      else setState({ data })
    }).catch(error => { if (!controller.signal.aborted) setState({ error }) })
    return () => controller.abort()
  }, [client, orderId, returnId, page, retry, refreshKey])
  return <section aria-label="Lịch sử hoàn tiền"><h3>Lịch sử hoàn tiền</h3>
    {state.loading && <p role="status">Đang tải hoàn tiền…</p>}
    {state.error && <p role="alert">{state.error.status === 403 ? 'Không có quyền xem hoàn tiền của chứng từ này.' : 'Không tải được hoàn tiền.'} <Button variant="secondary" onClick={() => setRetry(x => x + 1)}>Thử lại</Button></p>}
    {state.data && (state.data.items.length ? <>
      <div className="category-table-region" role="region" tabIndex={0} aria-label="Bảng hoàn tiền"><table className="category-table"><thead><tr>{['Mã hoàn / chứng từ', 'Số tiền', 'Phương thức', 'Thời điểm'].map(x => <th key={x} scope="col">{x}</th>)}</tr></thead>
        <tbody>{state.data.items.map(item => <tr key={item.refundNo}><th scope="row"><DocumentCode value={item.refundNo}/><br /><small>{item.orderNo} / {item.paymentNo}{item.returnNo ? ` / ${item.returnNo}` : ''}</small></th>
          <td>{formatVnd(item.amount)}</td><td>{paymentMethods[item.method]}</td><td>{formatVietnameseDate(item.refundedAt, { withTime: true })}</td></tr>)}</tbody></table></div>
      <RecordPagination result={state.data} noun="khoản hoàn" onPage={setPage} />
    </> : <p>Chưa có khoản hoàn tiền trong phạm vi được phép xem.</p>)}
  </section>
}
