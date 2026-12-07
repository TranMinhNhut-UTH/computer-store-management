import { useEffect, useRef, useState } from 'react'
import { customerClient } from '../../api/customers.js'
import { productClient } from '../../api/products.js'
import { salesClient } from '../../api/sales.js'
import { salesReturnsClient } from '../../api/salesReturns.js'
import { paymentClient } from '../../api/payments.js'
import { RefundPanel } from '../payments/RefundPanel.jsx'
import { PaymentPanel } from '../payments/PaymentPanel.jsx'
import { Button } from '../../components/ui/Button.jsx'
import { Card } from '../../components/ui/Card.jsx'
import { EmptyState } from '../../components/ui/EmptyState.jsx'
import { ListError } from '../../components/ui/ListError.jsx'
import { LoadingState } from '../../components/ui/LoadingState.jsx'
import { PageHeader } from '../../components/ui/PageHeader.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'
import { StatusBadge } from '../../components/ui/StatusBadge.jsx'
import { TextInput } from '../../components/ui/TextInput.jsx'
import { formatVietnameseDate } from '../../format/vietnameseDate.js'
import { CategoryDialog } from '../categories/CategoryDialog.jsx'
import '../categories/categories.css'
import { SalesReturnsPanel } from './SalesReturnsPanel.jsx'
import './sales.css'

const labels = { DRAFT: 'Nháp', CONFIRMED: 'Đã xác nhận', COMPLETED: 'Đã hoàn tất', CANCELLED: 'Đã hủy' }
const actionPermission = {
  create: 'SALE_CREATE', update: 'SALE_UPDATE', confirm: 'SALE_CONFIRM',
  complete: 'SALE_COMPLETE', cancel: 'SALE_CANCEL',
}
const emptyForm = { customerId: '', notes: '', productId: '', quantity: '1' }

function errorText(error) {
  switch (error?.status) {
    case 400: return 'Dữ liệu đơn bán chưa hợp lệ.'
    case 401: return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'
    case 403: return 'Tài khoản hiện không có quyền thực hiện thao tác này hoặc đơn không thuộc phạm vi của bạn.'
    case 404: return 'Không tìm thấy đơn bán, sản phẩm hoặc khách hàng.'
    case 409: return 'Đơn không còn ở trạng thái nháp, sản phẩm không hợp lệ hoặc tồn kho không đủ.'
    case 0: return 'Không thể kết nối đến máy chủ.'
    default: return 'Chưa thể xử lý yêu cầu. Vui lòng thử lại.'
  }
}

export function SalesPage({ permissions = [], client = salesClient, customersApi = customerClient,
  productsApi = productClient, returnsApi = salesReturnsClient, paymentsApi = paymentClient }) {
  const [query, setQuery] = useState({ status: '', from: '', to: '', page: 0 })
  const [reload, setReload] = useState(0)
  const [list, setList] = useState(null)
  const [dialog, setDialog] = useState(null)
  const [record, setRecord] = useState(null)
  const [values, setValues] = useState(emptyForm)
  const [cancelReason, setCancelReason] = useState('')
  const [customers, setCustomers] = useState([])
  const [products, setProducts] = useState([])
  const [lineValues, setLineValues] = useState({})
  const [failure, setFailure] = useState(null)
  const [saving, setSaving] = useState(false)
  const [notice, setNotice] = useState('')
  const writeLock = useRef(false)
  const ready = list?.query === query && list.reload === reload
  const result = ready ? list.result : null
  const can = action => permissions.includes(actionPermission[action])

  useEffect(() => {
    const controller = new AbortController()
    client.list(query, { signal: controller.signal }).then(
      data => { if (!controller.signal.aborted) setList({ query, reload, result: data }) },
      error => { if (!controller.signal.aborted) setList({ query, reload, error }) },
    )
    return () => controller.abort()
  }, [client, query, reload])

  function refresh(message) {
    setDialog(null)
    setRecord(null)
    setNotice(message)
    setReload(value => value + 1)
  }

  async function resources() {
    const [customerPage, productPage] = await Promise.all([
      customersApi.list({ active: 'true', size: 100 }),
      productsApi.list({ active: 'true', size: 100 }),
    ])
    setCustomers(customerPage.items)
    setProducts(productPage.items)
  }

  async function openCreate() {
    setFailure(null); setNotice(''); setValues(emptyForm); setDialog({ action: 'create', loading: true })
    try { await resources(); setDialog({ action: 'create' }) }
    catch (error) { setFailure(error); setDialog({ action: 'create' }) }
  }

  async function openDetail(id) {
    setFailure(null); setNotice(''); setRecord(null); setDialog({ action: 'detail', loading: true })
    try {
      const data = await client.detail(id)
      setRecord(data)
      if (data.status === 'DRAFT' && can('update')) await resources()
      setDialog({ action: 'detail' })
    } catch (error) { setFailure(error); setDialog({ action: 'detail' }) }
  }

  function close() {
    if (writeLock.current) return
    setDialog(null); setRecord(null); setFailure(null)
  }

  async function submit(event) {
    event.preventDefault()
    if (writeLock.current || !dialog) return
    writeLock.current = true
    setSaving(true); setFailure(null)
    try {
      if (dialog.action === 'create') {
        const created = await client.create({
          customerId: values.customerId || null, notes: values.notes || null,
        })
        setRecord(created); setDialog({ action: 'detail' }); setNotice('Đã tạo đơn bán nháp.')
      } else if (dialog.action === 'edit') {
        const updated = await client.update(record.id, {
          customerId: values.customerId || null, notes: values.notes || null,
        })
        setRecord(updated); setDialog({ action: 'detail' }); setNotice('Đã cập nhật thông tin đơn bán.')
      } else if (dialog.action === 'add-item') {
        const updated = await client.addItem(record.id, {
          productId: values.productId, quantity: values.quantity,
        })
        setRecord(updated); setValues({ ...values, productId: '', quantity: '1' })
        setDialog({ action: 'detail' }); setNotice('Đã thêm dòng hàng.')
      } else if (dialog.action === 'cancel') {
        const updated = await client.cancel(record.id, cancelReason)
        setRecord(updated); setDialog({ action: 'detail' }); setNotice('Đã hủy đơn bán.')
      }
      setReload(value => value + 1)
    } catch (error) { setFailure(error) }
    finally { writeLock.current = false; setSaving(false) }
  }

  async function modifyLine(action, item) {
    if (writeLock.current) return
    writeLock.current = true; setSaving(true); setFailure(null)
    try {
      const updated = action === 'delete'
        ? await client.deleteItem(record.id, item.id)
        : await client.updateItem(record.id, item.id, {
          productId: item.productId, quantity: lineValues[item.id] ?? item.quantity,
        })
      setRecord(updated); setNotice(action === 'delete' ? 'Đã xóa dòng hàng.' : 'Đã cập nhật dòng hàng.')
      setReload(value => value + 1)
    } catch (error) { setFailure(error) }
    finally { writeLock.current = false; setSaving(false) }
  }

  async function confirm() {
    if (!record || writeLock.current) return
    writeLock.current = true; setSaving(true); setFailure(null)
    try {
      setRecord(await client.confirm(record.id))
      setNotice('Đã xác nhận đơn bán và ghi nhận xuất kho.')
      setReload(value => value + 1)
    } catch (error) { setFailure(error) }
    finally { writeLock.current = false; setSaving(false) }
  }

  async function complete() {
    if (!record || writeLock.current) return
    writeLock.current = true; setSaving(true); setFailure(null)
    try {
      setRecord(await client.complete(record.id))
      setNotice('Đã ghi nhận bàn giao và hoàn tất đơn bán.')
      setReload(value => value + 1)
    } catch (error) { setFailure(error) }
    finally { writeLock.current = false; setSaving(false) }
  }

  function beginCancel() {
    setFailure(null); setCancelReason(''); setDialog({ action: 'cancel' })
  }

  function allowedActions() { return result?.allowedActions ?? [] }
  function actionAllowed(action) {
    const actions = dialog?.action === 'detail' && record ? record.allowedActions : allowedActions()
    return can(action) && actions.includes(actionPermission[action])
  }
  const status = item => labels[item.status] ?? item.status

  return <section className="category-page sales-page">
    <PageHeader title="Quản lý đơn bán" description="Tạo đơn nháp, quản lý dòng hàng và xác nhận xuất kho."
      actions={actionAllowed('create') && <Button onClick={openCreate}>Tạo đơn bán</Button>} />
    {notice && <p role="status" className="message message-success">{notice}</p>}
    <Card aria-label="Danh sách đơn bán">
      <form className="sales-filters" aria-label="Lọc đơn bán">
        <label>Trạng thái<select value={query.status} onChange={event => setQuery({
          ...query, status: event.target.value, page: 0,
        })}>
          <option value="">Tất cả</option>{Object.entries(labels).map(([key, value]) =>
            <option key={key} value={key}>{value}</option>)}
        </select></label>
        <label>Từ (UTC)<input type="datetime-local" value={query.from} onChange={event => setQuery({
          ...query, from: event.target.value, page: 0,
        })} /></label>
        <label>Đến (UTC, không gồm)<input type="datetime-local" value={query.to} onChange={event => setQuery({
          ...query, to: event.target.value, page: 0,
        })} /></label>
      </form>
      {!ready ? <LoadingState label="Đang tải đơn bán…" />
        : list.error ? <ListError status={list.error.status} message={errorText(list.error)}
          onRetry={() => setReload(value => value + 1)} />
          : result.items.length === 0 ? <EmptyState title="Chưa có đơn bán" description="Thay đổi bộ lọc hoặc tạo đơn nháp mới." />
            : <>
              <div className="category-table-region" role="region" aria-label="Danh sách đơn bán" tabIndex={0}>
                <table className="category-table">
                  <thead><tr>{['Mã đơn', 'Khách hàng', 'Trạng thái', 'Tổng tiền', 'Ngày tạo', 'Thao tác']
                    .map(label => <th key={label} scope="col">{label}</th>)}</tr></thead>
                  <tbody>{result.items.map(item => <tr key={item.id}>
                    <th scope="row">{item.orderNo}</th><td>{item.customerName || 'Khách vãng lai'}</td>
                    <td><StatusBadge variant={item.status === 'COMPLETED' ? 'success'
                      : item.status === 'CANCELLED' ? 'error' : 'warning'}>{status(item)}</StatusBadge></td>
                    <td>{item.totalAmount}</td>
                    <td><time dateTime={item.createdAt}>{formatVietnameseDate(item.createdAt, { withTime: true })}</time></td>
                    <td><Button variant="secondary" onClick={() => openDetail(item.id)}>Chi tiết</Button></td>
                  </tr>)}</tbody>
                </table>
              </div>
              <RecordPagination result={result} noun="đơn bán" onPage={page => setQuery({ ...query, page })} />
            </>}
    </Card>
    {dialog && <CategoryDialog title={dialog.action === 'create' ? 'Tạo đơn bán nháp'
      : dialog.action === 'edit' ? 'Sửa thông tin đơn bán'
        : dialog.action === 'add-item' ? 'Thêm dòng hàng'
          : dialog.action === 'cancel' ? 'Hủy đơn bán' : 'Chi tiết đơn bán'}
      titleId="sales-dialog-title" fallbackFocusId="page-title" busy={saving}
      ready={!dialog.loading} onClose={close}>
      {dialog.loading && <LoadingState label="Đang tải dữ liệu đơn bán…" />}
      {failure && <p role="alert" className="message message-error">{errorText(failure)}</p>}
      {dialog.action === 'cancel' && <form onSubmit={submit}>
        <fieldset disabled={saving}>
          <label className="csm-field">Lý do hủy
            <textarea required maxLength={500} value={cancelReason}
              onChange={event => setCancelReason(event.target.value)} />
          </label>
          <p className="csm-muted">{record?.status === 'CONFIRMED'
            ? 'Đơn đã xác nhận sẽ được hủy cùng hoàn tiền và đảo kho trong một giao dịch.'
            : 'Đơn nháp sẽ bị hủy mà không tạo biến động kho.'}</p>
        </fieldset>
        <footer><Button variant="secondary" disabled={saving} onClick={() => setDialog({ action: 'detail' })}>Quay lại</Button>
          <Button type="submit" loading={saving}>Xác nhận hủy đơn</Button></footer>
      </form>}
      {(dialog.action === 'create' || dialog.action === 'edit') && <form onSubmit={submit}>
        <fieldset disabled={saving}>
          <label className="csm-field">Khách hàng (không bắt buộc)<select value={values.customerId}
            onChange={event => setValues({ ...values, customerId: event.target.value })}>
            <option value="">Khách vãng lai</option>{customers.map(item =>
              <option key={item.id} value={item.id}>{item.code} — {item.fullName}</option>)}
          </select></label>
          <TextInput label="Ghi chú" maxLength={1000} value={values.notes}
            onChange={event => setValues({ ...values, notes: event.target.value })} />
        </fieldset>
        <footer><Button variant="secondary" disabled={saving} onClick={close}>Hủy</Button>
          <Button type="submit" loading={saving}>{dialog.action === 'create' ? 'Tạo đơn nháp' : 'Lưu thông tin'}</Button></footer>
      </form>}
      {record && dialog.action === 'detail' && <>
        <dl><div><dt>Mã đơn</dt><dd>{record.orderNo}</dd></div>
          <div><dt>Khách hàng</dt><dd>{record.customerName || 'Khách vãng lai'}</dd></div>
          <div><dt>Trạng thái</dt><dd>{status(record)}</dd></div>
          <div><dt>Tổng tiền</dt><dd>{record.totalAmount} VND</dd></div>
          <div><dt>Ghi chú</dt><dd>{record.notes || '—'}</dd></div></dl>
        <div className="sales-lines"><h3>Dòng hàng</h3>
          {record.items.length === 0 ? <p className="csm-muted">Chưa có dòng hàng.</p> : record.items.map(item =>
            <div className="sales-line" key={item.id}>
              <strong>{item.sku} — {item.productName}</strong>
              <span>Số lượng: {item.quantity} · {record.status === 'DRAFT' ? 'Giá tạm tính' : 'Đơn giá'}: {item.unitPrice} · Thành tiền: {item.lineTotal}</span>
              {record.status === 'DRAFT' && actionAllowed('update') && <>
                <label>Số lượng<input aria-label={`Số lượng ${item.sku}`} inputMode="numeric"
                  value={lineValues[item.id] ?? item.quantity}
                  onChange={event => setLineValues({ ...lineValues, [item.id]: event.target.value })} /></label>
                <div className="sales-actions"><Button variant="secondary" disabled={saving}
                  onClick={() => modifyLine('update', item)}>Lưu dòng</Button>
                  <Button variant="secondary" disabled={saving} onClick={() => modifyLine('delete', item)}>Xóa dòng</Button></div>
              </>}
            </div>)}
          {record.status === 'DRAFT' && <p className="csm-muted">Giá bán được chốt lại theo giá sản phẩm hiện hành khi xác nhận.</p>}
        </div>
        <RefundPanel orderId={record.id} permissions={permissions} refreshKey={reload} />
        <PaymentPanel orderId={record.id} permissions={permissions} client={paymentsApi} refreshKey={reload} />
        {record.status === 'COMPLETED' && permissions.includes('RETURN_READ')
          && <SalesReturnsPanel order={record} permissions={permissions} client={returnsApi}
            onTransition={() => setReload(value => value + 1)} />}
        {record.status === 'DRAFT' && actionAllowed('update') && <Button variant="secondary" onClick={() => {
          setFailure(null); setValues({ ...emptyForm, customerId: record.customerId ?? '', notes: record.notes ?? '' })
          setDialog({ action: 'edit' })
        }}>Sửa thông tin đơn</Button>}
        {record.status === 'DRAFT' && actionAllowed('update') && <Button variant="secondary" onClick={() => {
          setFailure(null); setValues(emptyForm); setDialog({ action: 'add-item' })
        }}>Thêm dòng hàng</Button>}
        {record.status === 'DRAFT' && actionAllowed('confirm') && <Button onClick={confirm}
          disabled={saving || record.items.length === 0}>Xác nhận bán và xuất kho</Button>}
        {record.status === 'CONFIRMED' && actionAllowed('complete') && <Button onClick={complete}
          disabled={saving}>Ghi nhận bàn giao</Button>}
        {['DRAFT', 'CONFIRMED'].includes(record.status) && actionAllowed('cancel') && <Button variant="secondary"
          disabled={saving} onClick={beginCancel}>Hủy đơn bán</Button>}
        <Button data-initial-focus variant="ghost" onClick={close}>Đóng</Button>
      </>}
      {dialog.action === 'add-item' && <form onSubmit={submit}>
        <fieldset disabled={saving}>
          <label className="csm-field">Sản phẩm<select required value={values.productId}
            onChange={event => setValues({ ...values, productId: event.target.value })}>
            <option value="">Chọn sản phẩm</option>{products.map(item =>
              <option key={item.id} value={item.id}>{item.sku} — {item.name}</option>)}
          </select></label>
          <TextInput label="Số lượng" name="quantity" inputMode="numeric" value={values.quantity}
            onChange={event => setValues({ ...values, quantity: event.target.value })} />
        </fieldset>
        <footer><Button variant="secondary" disabled={saving} onClick={() => setDialog({ action: 'detail' })}>Quay lại</Button>
          <Button type="submit" loading={saving} disabled={!values.productId}>Thêm dòng</Button></footer>
      </form>}
    </CategoryDialog>}
  </section>
}
