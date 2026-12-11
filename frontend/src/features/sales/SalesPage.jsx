import { DateFormatHint } from '../../components/ui/TextInput.jsx'
import { ProductAvailability } from './ProductAvailability.jsx'
import { SearchSelect } from '../../components/ui/SearchSelect.jsx'
import { DocumentCode } from '../../components/ui/DocumentCode.jsx'
import { formatVnd, formatQuantity, vietnamLocalToUtc } from '../../format/display.js'
import { ReturnInbox } from './ReturnInbox.jsx'
import { SuccessNotice } from '../../components/ui/SuccessNotice.jsx'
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
import { RequiredMark, TextInput } from '../../components/ui/TextInput.jsx'
import { formatVietnameseDate } from '../../format/vietnameseDate.js'
import '../categories/categories.css'
import { SalesReturnsPanel } from './SalesReturnsPanel.jsx'
import './sales.css'

const labels = { DRAFT: 'Nháp', CONFIRMED: 'Đã xác nhận', COMPLETED: 'Đã hoàn tất', CANCELLED: 'Đã hủy' }
const actionPermission = {
  create: 'SALE_CREATE', update: 'SALE_UPDATE', confirm: 'SALE_CONFIRM',
  complete: 'SALE_COMPLETE', cancel: 'SALE_CANCEL',
}
const emptyForm = { customerId: '', notes: '', productId: '', quantity: '1' }
const validDraftQuantity = value => /^[1-9][0-9]{0,18}$/.test(value) && BigInt(value) <= 9223372036854775807n
const estimatedLineTotal = line => validDraftQuantity(line.quantity) ? BigInt(line.sellingPrice) * BigInt(line.quantity) : 0n
const orderSteps = ['Đơn nháp', 'Xác nhận và xuất kho', 'Bàn giao và hoàn tất']

function OrderProgress({ status }) {
  const current = ['DRAFT', 'CONFIRMED', 'COMPLETED'].indexOf(status)
  if (current < 0) return null
  return <ol className="sales-workflow" aria-label="Tiến trình đơn">
    {orderSteps.map((step, index) => <li key={step} aria-current={current === index ? 'step' : undefined}
      data-state={current > index ? 'done' : current === index ? 'current' : 'pending'}>
      <span className="sales-step-number" aria-hidden="true">{current > index ? '✓' : index + 1}</span>{step}
    </li>)}
  </ol>
}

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
  productsApi = productClient, returnsApi = salesReturnsClient, paymentsApi = paymentClient, inboxRequest }) {
  const [targetReturnId, setTargetReturnId] = useState(null)
  const [query, setQuery] = useState({ status: '', from: '', to: '', q: '', creator: '', page: 0 })
  const draftProgress=useRef(null)
  const [draftLines,setDraftLines]=useState([])
  const [chosenProduct,setChosenProduct]=useState(null)
  const [chosenCustomer,setChosenCustomer]=useState(null)
  const [pickerRevision, setPickerRevision] = useState(0)
  const composer = useRef(null)
  const [uncertainCreate,setUncertainCreate]=useState(false)
  const [reload, setReload] = useState(0)
  const [list, setList] = useState(null)
  const [dialog, setDialog] = useState(null)
  const [record, setRecord] = useState(null)
  const [values, setValues] = useState(emptyForm)
  const [cancelReason, setCancelReason] = useState('')
  const [lineValues, setLineValues] = useState({})
  const [failure, setFailure] = useState(null)
  const [saving, setSaving] = useState(false)
  const [notice, setNotice] = useState('')
  const writeLock = useRef(false)
  const ready = list?.query === query && list.reload === reload
  const result = ready ? list.result : null
  const can = action => permissions.includes(actionPermission[action])

  useEffect(() => {
    if (pickerRevision && dialog?.action === 'create') composer.current?.querySelector('.csm-selector > button')?.focus()
  }, [pickerRevision, dialog?.action])

  useEffect(() => {
    const controller = new AbortController()
    client.list({...query,from:vietnamLocalToUtc(query.from),to:vietnamLocalToUtc(query.to)}, { signal: controller.signal }).then(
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

  async function resources() { /* SearchSelect loads bounded pages on demand. */ }

  async function openCreate() {
    draftProgress.current=null;setDraftLines([]);setChosenProduct(null);setChosenCustomer(null);setUncertainCreate(false)
    setPickerRevision(0)
    setFailure(null); setNotice(''); setValues(emptyForm); setDialog({ action: 'create', loading: true })
    try { await resources(); setDialog({ action: 'create' }) }
    catch (error) { setFailure(error); setDialog({ action: 'create' }) }
  }

  function addDraftLine() {
    if (saving || draftProgress.current || uncertainCreate || !chosenProduct
        || !validDraftQuantity(values.quantity) || draftLines.some(line => line.id === chosenProduct.id)) return
    setDraftLines(previous => [...previous, { ...chosenProduct, quantity: values.quantity }])
    setChosenProduct(null)
    setValues(previous => ({ ...previous, quantity: '1' }))
    setPickerRevision(previous => previous + 1)
  }

  async function openDetail(id, returnId = null) {
    setTargetReturnId(returnId)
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
        if (uncertainCreate || draftLines.some(line => !validDraftQuantity(line.quantity))) return
        if (!draftProgress.current) {
          try {
            draftProgress.current = await client.create({ customerId: values.customerId || null, notes: values.notes || null })
            setReload(value => value + 1)
          } catch (error) {
            if (!error.status || error.status >= 500) {
              setUncertainCreate(true)
              setReload(value => value + 1)
            }
            throw error
          }
        }
        let created=draftProgress.current
        if(draftLines.length){created=await client.detail(created.id);for(const line of draftLines){const existing=created.items.find(x=>x.productId===line.id);if(existing){if(existing.quantity!==line.quantity)throw {status:409};continue}created=await client.addItem(created.id,{productId:line.id,quantity:line.quantity})}}
        setRecord(created);setDialog({action:'detail'});setDraftLines([]);setNotice('Đã lưu đầy đủ đơn bán nháp và dòng hàng.')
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
  const draftLocked = saving || Boolean(draftProgress.current) || uncertainCreate
  const canEditLines = record?.status === 'DRAFT' && actionAllowed('update')
  const showReturns = record?.status === 'COMPLETED' && permissions.includes('RETURN_READ')

  return <section className="category-page sales-page">
    {!dialog && <PageHeader title="Quản lý đơn bán" description="Tạo đơn nháp, quản lý dòng hàng và xác nhận xuất kho."
      actions={actionAllowed('create') && <Button onClick={openCreate}>Tạo đơn bán</Button>} />}
    {notice && <SuccessNotice>{notice}</SuccessNotice>}
    <div hidden={Boolean(dialog)}><ReturnInbox permissions={permissions} onOpen={openDetail} refreshKey={reload} request={inboxRequest} />
    <Card aria-label="Danh sách đơn bán">
      <form className="sales-filters" aria-label="Lọc đơn bán" onSubmit={e=>e.preventDefault()}>
        <TextInput label="Tìm mã đơn hoặc khách hàng" value={query.q} onChange={e=>setQuery({...query,q:e.target.value,page:0})}/>
        {permissions.includes('RETURN_CONFIRM')&&<TextInput label="Nhân viên bán hàng (tên hoặc username)" value={query.creator} onChange={e=>setQuery({...query,creator:e.target.value,page:0})}/>}
        <label>Trạng thái<select value={query.status} onChange={event => setQuery({
          ...query, status: event.target.value, page: 0,
        })}>
          <option value="">Tất cả</option>{Object.entries(labels).map(([key, value]) =>
            <option key={key} value={key}>{value}</option>)}
        </select></label>
        <label>Từ (giờ Việt Nam)<DateFormatHint /><input type="datetime-local" value={query.from} onChange={event => setQuery({
          ...query, from: event.target.value, page: 0,
        })} /></label>
        <label>Đến (giờ Việt Nam, không gồm)<DateFormatHint /><input type="datetime-local" value={query.to} onChange={event => setQuery({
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
                    <th scope="row"><DocumentCode value={item.orderNo}/></th><td>{item.customerName || 'Khách vãng lai'}</td>
                    <td><StatusBadge variant={item.status === 'COMPLETED' ? 'success'
                      : item.status === 'CANCELLED' ? 'error' : 'warning'}>{status(item)}</StatusBadge></td>
                    <td>{formatVnd(item.totalAmount)}</td>
                    <td><time dateTime={item.createdAt}>{formatVietnameseDate(item.createdAt, { withTime: true })}</time></td>
                    <td><Button variant="secondary" onClick={() => openDetail(item.id)}>Chi tiết</Button></td>
                  </tr>)}</tbody>
                </table>
              </div>
              <RecordPagination result={result} noun="đơn bán" onPage={page => setQuery({ ...query, page })} />
            </>}
    </Card>
    </div>
    {dialog && <SalesWorkspace title={dialog.action === 'create' ? 'Tạo đơn bán nháp'
      : dialog.action === 'edit' ? 'Sửa thông tin đơn bán'
        : dialog.action === 'add-item' ? 'Thêm dòng hàng'
          : dialog.action === 'cancel' ? 'Hủy đơn bán' : 'Chi tiết đơn bán'}
      busy={saving} onClose={close}>
      {dialog.loading && <LoadingState label="Đang tải dữ liệu đơn bán…" />}
      {failure && <p role="alert" className="message message-error">{errorText(failure)}</p>}
      {dialog.action === 'cancel' && <form onSubmit={submit}>
        <fieldset disabled={saving}>
          <label className="csm-field">Lý do hủy<RequiredMark />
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
        <fieldset className="sales-customer-fields" disabled={saving}>
          <SearchSelect label="Khách hàng (không bắt buộc)" value={values.customerId}
            selectedLabel={chosenCustomer?.fullName ?? record?.customerName} client={customersApi}
            labelFor={item => item.code + ' — ' + item.fullName}
            onChange={customerId => setValues(previous => ({ ...previous, customerId }))}
            onSelect={setChosenCustomer} disabled={Boolean(draftProgress.current) && dialog.action === 'create'} />
          <TextInput disabled={Boolean(draftProgress.current) && dialog.action === 'create'}
            label="Ghi chú" optional maxLength={1000} value={values.notes}
            onChange={event => setValues(previous => ({ ...previous, notes: event.target.value }))} />
        </fieldset>
        {dialog.action === 'create' && <section ref={composer} className="sales-composer" aria-label="Dòng hàng nháp">
          <h3>Thêm sản phẩm</h3>
          <div className="sales-composer-controls">
            <SearchSelect key={pickerRevision} label="Sản phẩm" value={chosenProduct?.id ?? ''}
              selectedLabel={chosenProduct ? chosenProduct.sku + ' — ' + chosenProduct.name : undefined}
              client={productsApi} labelFor={item => item.sku + ' — ' + item.name}
              disabled={draftLocked} onChange={() => {}} onSelect={setChosenProduct} />
            <TextInput id="sales-add-quantity" label="Số lượng thêm" inputMode="numeric" value={values.quantity}
              disabled={draftLocked || !chosenProduct}
              error={chosenProduct && !validDraftQuantity(values.quantity) ? 'Nhập số lượng nguyên dương hợp lệ.' : undefined}
              onChange={event => setValues(previous => ({ ...previous, quantity: event.target.value }))} />
            <Button variant="secondary" onClick={addDraftLine}
              disabled={draftLocked || !chosenProduct || !validDraftQuantity(values.quantity)
                || draftLines.some(line => line.id === chosenProduct.id)}>Thêm sản phẩm</Button>
          </div>
          {chosenProduct && <div className="sales-product-preview">
            <span>Giá tạm tính: <strong>{formatVnd(chosenProduct.sellingPrice)}</strong></span>
            <ProductAvailability productId={chosenProduct.id} permissions={permissions} />
          </div>}
          {chosenProduct && draftLines.some(line => line.id === chosenProduct.id)
            && <p className="csm-muted">Sản phẩm đã có trong đơn. Chỉnh số lượng ở bảng bên dưới.</p>}
          <h3>Sản phẩm đã thêm <span className="sales-count">{draftLines.length}</span></h3>
          {draftLines.length ? <div className="sales-table-region" role="region" aria-label="Sản phẩm dự kiến" tabIndex={0}>
            <table className="sales-item-table">
              <thead><tr><th scope="col">Sản phẩm / SKU</th><th scope="col">Số lượng</th><th scope="col">Đơn giá tạm tính</th>
                <th scope="col">Thành tiền</th><th scope="col">Thao tác</th></tr></thead>
              <tbody>{draftLines.map(line => <tr key={line.id}>
                <th scope="row">{line.name}<small>{line.sku}</small></th>
                <td><TextInput label={'Số lượng nháp ' + line.sku} value={line.quantity} inputMode="numeric"
                  disabled={draftLocked} error={!validDraftQuantity(line.quantity) ? 'Số lượng không hợp lệ.' : undefined}
                  onChange={event => {
                    const quantity = event.target.value
                    setDraftLines(previous => previous.map(item => item.id === line.id ? { ...item, quantity } : item))
                  }} /></td>
                <td>{formatVnd(line.sellingPrice)}</td><td>{formatVnd(estimatedLineTotal(line))}</td>
                <td><Button variant="secondary" disabled={draftLocked} aria-label={'Bỏ dòng ' + line.sku}
                  onClick={() => setDraftLines(previous => previous.filter(item => item.id !== line.id))}>Bỏ dòng</Button></td>
              </tr>)}</tbody>
            </table>
          </div> : <p className="sales-empty-lines">Chưa có sản phẩm. Chọn SKU, nhập số lượng rồi bấm Thêm sản phẩm.</p>}
          {draftProgress.current && <p role="status">Đã có đơn nháp {draftProgress.current.orderNo}. Thử lại đối chiếu dòng đã lưu, không tạo đơn mới.</p>}
          {uncertainCreate && <p role="alert">Chưa xác định kết quả tạo đơn. Quay về danh sách kiểm tra trước; không tự gửi lại để tránh tạo trùng.</p>}
        </section>}
        <footer className="sales-sticky-actions">
          {dialog.action === 'create' && <div className="sales-draft-total">
            <span>Tổng tạm tính</span>
            <strong data-draft-total>{formatVnd(draftLines.reduce((sum, line) => sum + estimatedLineTotal(line), 0n))}</strong>
          </div>}
          <div className="sales-actions sales-primary-actions">
            <Button variant="secondary" disabled={saving} onClick={close}>Hủy</Button>
            <Button type="submit" loading={saving}
              disabled={uncertainCreate || (dialog.action === 'create' && draftLines.some(line => !validDraftQuantity(line.quantity)))}>
              {dialog.action === 'create' ? 'Lưu đơn nháp' : 'Lưu thông tin'}
            </Button>
          </div>
        </footer>
      </form>}
      {record && dialog.action === 'detail' && <>
        <div className="sales-order-heading">
          <div><span className="sales-order-caption">Mã đơn bán</span><DocumentCode value={record.orderNo} /></div>
          <StatusBadge variant={record.status === 'COMPLETED' ? 'success' : record.status === 'CONFIRMED' ? 'warning' : 'neutral'}>
            {status(record)}
          </StatusBadge>
          <div className="sales-order-total"><span>{record.status === 'DRAFT' ? 'Tổng tạm tính' : 'Tổng tiền đơn'}</span>
            <strong>{formatVnd(record.totalAmount)}</strong></div>
        </div>
        <OrderProgress status={record.status} />
        {record.status === 'CONFIRMED' && <p className="sales-handoff-note">Có thể ghi nhận bàn giao khi đơn còn phải thu. Theo dõi khoản thu trong phần Thanh toán.</p>}
        <nav className="sales-section-nav" aria-label="Các phần đơn bán">
          <a href="#sales-general">Thông tin chung</a><a href="#sales-products">Dòng hàng</a>
          {permissions.includes('PAYMENT_READ') && <a href="#sales-payment">Thanh toán</a>}
          {showReturns && <a href="#sales-returns">Trả hàng</a>}
          {permissions.includes('REFUND_READ') && <a href="#sales-refunds">Hoàn tiền</a>}
        </nav>
        <section id="sales-general" className="sales-detail-section">
          <h3>Thông tin chung</h3>
          <dl className="sales-order-grid">
            <div><dt>Khách hàng</dt><dd>{record.customerName || 'Khách vãng lai'}</dd></div>
            <div><dt>Người lập</dt><dd>{record.creatorFullName ?? record.createdBy}
              {record.creatorFullName && record.creatorFullName !== record.createdBy && <small>{record.createdBy}</small>}</dd></div>
            <div><dt>Tạo lúc</dt><dd>{formatVietnameseDate(record.createdAt, { withTime: true })}</dd></div>
            <div><dt>Ghi chú</dt><dd>{record.notes || '—'}</dd></div>
          </dl>
        </section>
        <section id="sales-products" className="sales-detail-section">
          <h3>Dòng hàng <span className="sales-count">{record.items.length}</span></h3>
          {record.items.length === 0 ? <p className="sales-empty-lines">Chưa có dòng hàng.</p>
            : <div className="sales-table-region" role="region" aria-label="Dòng hàng đã lưu" tabIndex={0}>
              <table className="sales-item-table">
                <thead><tr><th scope="col">Sản phẩm / SKU</th><th scope="col">Số lượng</th>
                  <th scope="col">{record.status === 'DRAFT' ? 'Đơn giá tạm tính' : 'Đơn giá'}</th>
                  <th scope="col">Thành tiền</th>{canEditLines && <th scope="col">Thao tác</th>}</tr></thead>
                <tbody>{record.items.map(item => <tr key={item.id}>
                  <th scope="row">{item.productName}<small>{item.sku}</small></th>
                  <td>{canEditLines ? <input aria-label={'Số lượng ' + item.sku} inputMode="numeric" disabled={saving}
                    value={lineValues[item.id] ?? item.quantity}
                    onChange={event => setLineValues({ ...lineValues, [item.id]: event.target.value })} />
                    : formatQuantity(item.quantity)}</td>
                  <td>{formatVnd(item.unitPrice)}</td><td>{formatVnd(item.lineTotal)}</td>
                  {canEditLines && <td><div className="sales-actions">
                    <Button variant="secondary" disabled={saving} onClick={() => modifyLine('update', item)}>Lưu dòng</Button>
                    <Button variant="secondary" disabled={saving} onClick={() => modifyLine('delete', item)}>Xóa dòng</Button>
                  </div></td>}
                </tr>)}</tbody>
              </table>
            </div>}
          {record.status === 'DRAFT' && <p className="csm-muted">Giá bán được chốt theo giá sản phẩm khi xác nhận.</p>}
        </section>
        {permissions.includes('PAYMENT_READ') && <section id="sales-payment" className="sales-detail-section">
          <PaymentPanel orderId={record.id} permissions={permissions} client={paymentsApi} refreshKey={reload} />
        </section>}
        {showReturns && <section id="sales-returns" className="sales-detail-section">
          <p>Trả hàng cần đơn hoàn tất, đã thu đủ và còn hạn 7 ngày theo giờ Việt Nam. Chỉ quản lý xác nhận.</p>
          <SalesReturnsPanel key={record.id} order={record} permissions={permissions} client={returnsApi} targetReturnId={targetReturnId}
            onTransition={() => setReload(value => value + 1)} />
        </section>}
        {permissions.includes('REFUND_READ') && <section id="sales-refunds" className="sales-detail-section">
          <RefundPanel orderId={record.id} permissions={permissions} refreshKey={reload} />
        </section>}
        <div className="sales-sticky-actions sales-detail-actions">{record.status === 'DRAFT' && actionAllowed('update') && <Button variant="secondary" onClick={() => {
          setFailure(null); setValues({ ...emptyForm, customerId: record.customerId ?? '', notes: record.notes ?? '' })
          setDialog({ action: 'edit' })
        }}>Sửa thông tin đơn</Button>}
        {record.status === 'DRAFT' && actionAllowed('update') && <Button variant="secondary" onClick={() => {
          setFailure(null); setValues(emptyForm); setChosenProduct(null); setDialog({ action: 'add-item' })
        }}>Thêm dòng hàng</Button>}
        {['DRAFT', 'CONFIRMED'].includes(record.status) && actionAllowed('cancel') && <Button variant="secondary"
          disabled={saving} onClick={beginCancel}>Hủy đơn bán</Button>}
        {record.status === 'DRAFT' && actionAllowed('confirm') && <Button onClick={confirm}
          disabled={saving || record.items.length === 0}>Xác nhận bán và xuất kho</Button>}
        {record.status === 'CONFIRMED' && actionAllowed('complete') && <Button onClick={complete}
          disabled={saving}>Ghi nhận bàn giao</Button>}
        </div>
      </>}
      {dialog.action === 'add-item' && <form onSubmit={submit}>
        <fieldset disabled={saving}>
          <SearchSelect label="Sản phẩm" value={values.productId} selectedLabel={chosenProduct?.name} client={productsApi} labelFor={x=>`${x.sku} — ${x.name}`} onChange={productId=>setValues({...values,productId})} onSelect={setChosenProduct}/>
          <TextInput label="Số lượng" name="quantity" inputMode="numeric" value={values.quantity}
            onChange={event => setValues({ ...values, quantity: event.target.value })} />
        </fieldset>
        <footer><Button variant="secondary" disabled={saving} onClick={() => setDialog({ action: 'detail' })}>Quay lại</Button>
          <Button type="submit" loading={saving} disabled={!values.productId}>Thêm dòng</Button></footer>
      </form>}
    </SalesWorkspace>}
  </section>
}

function SalesWorkspace({ title, onClose, busy, children }) { return <section className="sales-workspace" aria-labelledby="page-title" aria-busy={busy}><header className="sales-workspace-header"><h1 id="page-title" tabIndex={-1}>{title}</h1><Button variant="secondary" disabled={busy} onClick={onClose}>Về danh sách đơn</Button></header>{children}</section> }
