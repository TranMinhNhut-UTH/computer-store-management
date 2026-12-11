import { DateFormatHint } from '../../components/ui/TextInput.jsx'
import { SearchSelect } from '../../components/ui/SearchSelect.jsx'
import { SuccessNotice } from '../../components/ui/SuccessNotice.jsx'
import { useEffect, useRef, useState } from 'react'
import { purchaseClient } from '../../api/purchases.js'
import { supplierClient } from '../../api/suppliers.js'
import { productClient } from '../../api/products.js'
import { Button } from '../../components/ui/Button.jsx'
import { Card } from '../../components/ui/Card.jsx'
import { EmptyState } from '../../components/ui/EmptyState.jsx'
import { ListError } from '../../components/ui/ListError.jsx'
import { LoadingState } from '../../components/ui/LoadingState.jsx'
import { PageHeader } from '../../components/ui/PageHeader.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'
import { StatusBadge } from '../../components/ui/StatusBadge.jsx'
import { RequiredMark, TextInput } from '../../components/ui/TextInput.jsx'
import { CategoryDialog } from '../categories/CategoryDialog.jsx'
import { formatVietnameseDate } from '../../format/vietnameseDate.js'
import { formatVnd, vietnamLocalToUtc } from '../../format/display.js'
import '../categories/categories.css'
import './purchases.css'

const labels = { DRAFT: 'Nháp', CONFIRMED: 'Đã xác nhận', CANCELLED: 'Đã hủy' }
const actionPermission = {
  create: 'PURCHASE_CREATE', update: 'PURCHASE_UPDATE',
  confirm: 'PURCHASE_CONFIRM', cancel: 'PURCHASE_CANCEL',
}
const emptyForm = { supplierId: '', notes: '', productId: '', quantity: '1', unitCost: '0' }

function errorText(error) {
  switch (error?.status) {
    case 400: return 'Dữ liệu phiếu nhập chưa hợp lệ.'
    case 401: return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'
    case 403: return 'Tài khoản hiện không có quyền thực hiện thao tác này.'
    case 404: return 'Không tìm thấy phiếu nhập, sản phẩm hoặc nhà cung cấp.'
    case 409: return 'Phiếu không còn ở trạng thái nháp, sản phẩm không hợp lệ hoặc có xung đột dữ liệu.'
    case 0: return 'Không thể kết nối đến máy chủ.'
    default: return 'Chưa thể xử lý yêu cầu. Vui lòng thử lại.'
  }
}

export function PurchasePage({ permissions = [], client = purchaseClient,
  suppliersApi = supplierClient, productsApi = productClient }) {
  const [query, setQuery] = useState({ status: '', from: '', to: '', page: 0 })
  const [reload, setReload] = useState(0)
  const [list, setList] = useState(null)
  const [dialog, setDialog] = useState(null)
  const [record, setRecord] = useState(null)
  const [values, setValues] = useState(emptyForm)
  const [suppliers, setSuppliers] = useState([])
  const [failure, setFailure] = useState(null)
  const [saving, setSaving] = useState(false)
  const [notice, setNotice] = useState('')
  const writeLock = useRef(false)
  const ready = list?.query === query && list.reload === reload
  const result = ready ? list.result : null
  const can = action => permissions.includes(actionPermission[action])

  useEffect(() => {
    const controller = new AbortController()
    const { from, to } = query
    client.list({ ...query, from: vietnamLocalToUtc(from), to: vietnamLocalToUtc(to) }, { signal: controller.signal }).then(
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
    const supplierPage = await suppliersApi.list({ active: 'true', size: 100 })
    setSuppliers(supplierPage.items)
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
        const created = await client.create({ supplierId: values.supplierId, notes: values.notes || null })
        setRecord(created); setDialog({ action: 'detail' }); setNotice('Đã tạo phiếu nhập nháp.')
      } else if (dialog.action === 'edit') {
        const updated = await client.update(record.id, { supplierId: values.supplierId, notes: values.notes || null })
        setRecord(updated); setDialog({ action: 'detail' }); setNotice('Đã cập nhật thông tin phiếu nhập.')
      } else if (dialog.action === 'add-item') {
        const updated = await client.addItem(record.id, {
          productId: values.productId, quantity: values.quantity, unitCost: values.unitCost,
        })
        setRecord(updated); setValues({ ...values, productId: '', quantity: '1', unitCost: '0' })
        setDialog({ action: 'detail' }); setNotice('Đã thêm dòng hàng.')
      } else if (dialog.action === 'cancel') {
        const updated = await client.cancel(record.id, values.reason)
        setRecord(updated); setDialog({ action: 'detail' }); setNotice('Đã hủy phiếu nhập nháp.')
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
          productId: item.productId, quantity: item.editQuantity, unitCost: item.editUnitCost,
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
      setNotice('Đã xác nhận phiếu nhập và ghi nhận nhập kho.')
      setReload(value => value + 1)
    } catch (error) { setFailure(error) }
    finally { writeLock.current = false; setSaving(false) }
  }

  function allowedActions() { return result?.allowedActions ?? [] }
  function actionAllowed(action) { return can(action) && allowedActions().includes(actionPermission[action]) }
  const status = item => labels[item.status] ?? item.status

  return <section className="category-page purchase-page">
    <PageHeader title="Quản lý phiếu nhập" description="Tạo phiếu nháp, quản lý dòng hàng và xác nhận nhập kho."
      actions={actionAllowed('create') && <Button onClick={openCreate}>Tạo phiếu nhập</Button>} />
    {notice && <SuccessNotice>{notice}</SuccessNotice>}
    <Card aria-label="Danh sách phiếu nhập">
      <form className="purchase-filters" aria-label="Lọc phiếu nhập" onSubmit={event => {
        event.preventDefault()
        const form = new FormData(event.currentTarget)
        setQuery({ status: String(form.get('status') ?? ''), from: String(form.get('from') ?? ''),
          to: String(form.get('to') ?? ''), page: 0 })
      }}>
        <label>Trạng thái<select name="status" value={query.status} onChange={event => setQuery({ ...query, status: event.target.value, page: 0 })}>
          <option value="">Tất cả</option>{Object.entries(labels).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
        </select></label>
        <label>Từ (giờ Việt Nam)<DateFormatHint /><input name="from" type="datetime-local" value={query.from}
          onChange={event => setQuery({ ...query, from: event.target.value, page: 0 })} /></label>
        <label>Đến trước (giờ Việt Nam)<DateFormatHint /><input name="to" type="datetime-local" value={query.to}
          onChange={event => setQuery({ ...query, to: event.target.value, page: 0 })} /></label>
      </form>
      {!ready ? <LoadingState label="Đang tải phiếu nhập…" />
        : list.error ? <ListError status={list.error.status} message={errorText(list.error)}
          onRetry={() => setReload(value => value + 1)} />
          : result.items.length === 0 ? <EmptyState title="Chưa có phiếu nhập" description="Thay đổi bộ lọc hoặc tạo phiếu nháp mới." />
            : <>
              <div className="category-table-region" role="region" aria-label="Danh sách phiếu nhập" tabIndex={0}>
                <table className="category-table">
                  <thead><tr>{['Mã phiếu', 'Nhà cung cấp', 'Trạng thái', 'Tổng tiền', 'Người tạo', 'Ngày tạo', 'Thao tác']
                    .map(label => <th key={label} scope="col">{label}</th>)}</tr></thead>
                  <tbody>{result.items.map(item => <tr key={item.id}>
                    <th scope="row">{item.documentNo}</th><td>{item.supplierName}</td>
                    <td><StatusBadge variant={item.status === 'CONFIRMED' ? 'success' : item.status === 'CANCELLED' ? 'error' : 'warning'}>{status(item)}</StatusBadge></td>
                    <td>{formatVnd(item.totalAmount)}</td><td>{item.createdBy}</td>
                    <td><time dateTime={item.createdAt}>{formatVietnameseDate(item.createdAt, { withTime: true })}</time></td>
                    <td><Button variant="secondary" onClick={() => openDetail(item.id)}>Chi tiết</Button></td>
                  </tr>)}</tbody>
                </table>
              </div>
              <RecordPagination result={result} noun="phiếu nhập" onPage={page => setQuery({ ...query, page })} />
            </>}
    </Card>
    {dialog && <CategoryDialog title={dialog.action === 'create' ? 'Tạo phiếu nhập nháp'
      : dialog.action === 'edit' ? 'Sửa thông tin phiếu nhập'
      : dialog.action === 'add-item' ? 'Thêm dòng hàng'
        : dialog.action === 'cancel' ? 'Hủy phiếu nháp' : 'Chi tiết phiếu nhập'}
      wide={dialog.action === 'detail'} titleId="purchase-dialog-title" fallbackFocusId="page-title" busy={saving}
      ready={!dialog.loading} onClose={close}>
      {dialog.loading && <LoadingState label="Đang tải dữ liệu phiếu nhập…" />}
      {failure && <p role="alert" className="message message-error">{errorText(failure)}</p>}
      {dialog.action === 'create' && <form onSubmit={submit}>
        <fieldset disabled={saving}>
          <label className="csm-field">Nhà cung cấp<RequiredMark /><select required value={values.supplierId}
            onChange={event => setValues({ ...values, supplierId: event.target.value })}>
            <option value="">Chọn nhà cung cấp</option>{suppliers.map(item =>
              <option key={item.id} value={item.id}>{item.code} — {item.name}</option>)}
          </select></label>
          <TextInput label="Ghi chú" maxLength={1000} value={values.notes}
            onChange={event => setValues({ ...values, notes: event.target.value })} />
        </fieldset>
        <footer><Button variant="secondary" disabled={saving} onClick={close}>Hủy</Button>
          <Button type="submit" loading={saving} disabled={!values.supplierId}>Tạo phiếu nháp</Button></footer>
      </form>}
      {dialog.action === 'edit' && <form onSubmit={submit}>
        <fieldset disabled={saving}>
          <label className="csm-field">Nhà cung cấp<RequiredMark /><select required value={values.supplierId}
            onChange={event => setValues({ ...values, supplierId: event.target.value })}>
            <option value="">Chọn nhà cung cấp</option>{suppliers.map(item =>
              <option key={item.id} value={item.id}>{item.code} — {item.name}</option>)}
          </select></label>
          <TextInput label="Ghi chú" maxLength={1000} value={values.notes}
            onChange={event => setValues({ ...values, notes: event.target.value })} />
        </fieldset>
        <footer><Button variant="secondary" disabled={saving} onClick={() => setDialog({ action: 'detail' })}>Quay lại</Button>
          <Button type="submit" loading={saving} disabled={!values.supplierId}>Lưu thông tin</Button></footer>
      </form>}
      {record && dialog.action === 'detail' && <>
        <dl><div><dt>Mã phiếu</dt><dd>{record.documentNo}</dd></div><div><dt>Nhà cung cấp</dt><dd>{record.supplierName}</dd></div>
          <div><dt>Trạng thái</dt><dd>{status(record)}</dd></div><div><dt>Tổng tiền</dt><dd>{formatVnd(record.totalAmount)}</dd></div>
          <div><dt>Ghi chú</dt><dd>{record.notes || '—'}</dd></div></dl>
        <div className="purchase-lines"><h3>Dòng hàng</h3>
          {record.items.length === 0 ? <p className="csm-muted">Chưa có dòng hàng.</p> : record.items.map(item =>
            <div className="purchase-line" key={item.id}>
              <strong>{item.sku} — {item.productName}</strong>
              <span>Số lượng: {item.quantity} · Giá nhập: {formatVnd(item.unitCost)} · Thành tiền: {formatVnd(item.lineTotal)}</span>
              {record.status === 'DRAFT' && actionAllowed('update') && <>
                <label>Số lượng<input aria-label={`Số lượng ${item.sku}`} inputMode="numeric" defaultValue={item.quantity}
                  onChange={event => { item.editQuantity = event.target.value }} /></label>
                <label>Đơn giá nhập<input aria-label={`Đơn giá ${item.sku}`} inputMode="numeric" defaultValue={item.unitCost}
                  onChange={event => { item.editUnitCost = event.target.value }} /></label>
                <div className="purchase-actions"><Button variant="secondary" disabled={saving}
                  onClick={() => modifyLine('update', { ...item, editQuantity: item.editQuantity ?? item.quantity, editUnitCost: item.editUnitCost ?? item.unitCost })}>Lưu dòng</Button>
                  <Button variant="secondary" disabled={saving} onClick={() => modifyLine('delete', item)}>Xóa dòng</Button></div>
              </>}
            </div>)}
        </div>
        {record.status === 'DRAFT' && actionAllowed('update') && <Button variant="secondary" onClick={() => {
          setFailure(null); setValues({ ...emptyForm, supplierId: record.supplierId, notes: record.notes ?? '' })
          setDialog({ action: 'edit' })
        }}>Sửa thông tin phiếu</Button>}
        {record.status === 'DRAFT' && actionAllowed('update') && <Button variant="secondary" onClick={() => {
          setFailure(null); setValues({ ...emptyForm, supplierId: record.supplierId }); setDialog({ action: 'add-item' })
        }}>Thêm dòng hàng</Button>}
        {record.status === 'DRAFT' && actionAllowed('confirm') && <Button onClick={confirm} disabled={saving || record.items.length === 0}>Xác nhận nhập kho</Button>}
        {record.status === 'DRAFT' && actionAllowed('cancel') && <Button variant="secondary" onClick={() => {
          setValues({ ...emptyForm, reason: '' }); setDialog({ action: 'cancel' })
        }}>Hủy phiếu</Button>}
        <Button data-initial-focus variant="ghost" onClick={close}>Đóng</Button>
      </>}
      {dialog.action === 'add-item' && <form onSubmit={submit}>
        <fieldset disabled={saving}>
          <SearchSelect label="Sản phẩm (SKU hoặc tên)" name="productId" required value={values.productId}
            client={productsApi} labelFor={item => item.sku + ' — ' + item.name}
            onChange={productId => setValues(previous => ({ ...previous, productId }))} />
          <TextInput label="Số lượng" name="quantity" required inputMode="numeric" value={values.quantity}
            onChange={event => setValues({ ...values, quantity: event.target.value })} />
          <TextInput label="Đơn giá nhập (VND)" name="unitCost" required inputMode="numeric" value={values.unitCost}
            onChange={event => setValues({ ...values, unitCost: event.target.value })} />
        </fieldset>
        <footer><Button variant="secondary" disabled={saving} onClick={() => setDialog({ action: 'detail' })}>Quay lại</Button>
          <Button type="submit" loading={saving} disabled={!values.productId}>Thêm dòng</Button></footer>
      </form>}
      {dialog.action === 'cancel' && <form onSubmit={submit}>
        <TextInput label="Lý do hủy" required maxLength={500} value={values.reason}
          onChange={event => setValues({ ...values, reason: event.target.value })} />
        <footer><Button variant="secondary" disabled={saving} onClick={() => setDialog({ action: 'detail' })}>Quay lại</Button>
          <Button type="submit" loading={saving} disabled={!values.reason.trim()}>Xác nhận hủy</Button></footer>
      </form>}
    </CategoryDialog>}
  </section>
}
