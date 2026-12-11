import { createApiTransport } from '../../api/client.js'
import { useEffect, useMemo, useState } from 'react'
import { staffClient } from '../../api/staff.js'
import { directoryClient } from '../../api/directory.js'
import { salesClient } from '../../api/sales.js'
import { purchaseClient } from '../../api/purchases.js'
import { reportsClient } from '../../api/reports.js'
import { inventoryClient } from '../../api/inventory.js'
import { Card } from '../../components/ui/Card.jsx'
import { Button } from '../../components/ui/Button.jsx'
import { LoadingState } from '../../components/ui/LoadingState.jsx'
import { EmptyState } from '../../components/ui/EmptyState.jsx'
import { formatVnd, formatQuantity } from '../../format/display.js'
import { navigateTo } from '../../app/navigation.js'
import './dashboard.css'

const defaultClients = {
  staff: staffClient,
  directory: directoryClient,
  sales: salesClient,
  purchase: purchaseClient,
  reports: reportsClient,
  inventory: inventoryClient,
  request: (...args) => createApiTransport()(...args),
}
const today = () => new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit',
}).format(new Date())
const statusLabels = {
  DRAFT: 'Đơn nháp',
  CONFIRMED: 'Đơn đã xác nhận',
  COMPLETED: 'Đơn hoàn tất',
  CANCELLED: 'Đơn đã hủy',
}

function dashboardFor(permissions) {
  if (permissions.includes('EMPLOYEE_READ')) return {
    key: 'admin', roleLabel: 'Quản trị viên', title: 'Quản lý nhân sự',
    description: 'Theo dõi tài khoản nhân viên và truy cập nhanh vào quản lý nhân sự.',
  }
  if (permissions.includes('REPORT_REVENUE_READ')) return {
    key: 'manager', roleLabel: 'Quản lý cửa hàng', title: 'Tổng quan quản lý',
    description: 'Các số liệu vận hành cần chú ý trong ngày.',
  }
  if (permissions.includes('SALE_READ')) return {
    key: 'sales', roleLabel: 'Nhân viên bán hàng', title: 'Không gian bán hàng',
    description: 'Theo dõi đơn bán và các khoản cần xử lý trong phạm vi của bạn.',
  }
  if (permissions.includes('PURCHASE_READ')) return {
    key: 'warehouse', roleLabel: 'Nhân viên kho', title: 'Không gian kho',
    description: 'Truy cập nhanh các công việc nhập hàng, tồn kho và kiểm kê.',
  }
  return {
    key: 'general', roleLabel: 'Tài khoản nội bộ', title: 'Tổng quan',
    description: 'Các số liệu được hiển thị theo quyền của tài khoản.',
  }
}

function quickLinksFor(permissions) {
  const links = []
  if (permissions.includes('SALE_READ') || permissions.includes('SALE_CREATE')) {
    links.push({ target: 'sales', label: 'Quản lý đơn bán' })
  }
  if (permissions.includes('PURCHASE_READ') || permissions.includes('PURCHASE_CREATE')) {
    links.push({ target: 'purchases', label: 'Phiếu nhập hàng' })
  }
  if (permissions.includes('INVENTORY_READ')) {
    links.push({ target: 'inventory', label: permissions.includes('INVENTORY_LEDGER_READ') ? 'Tồn kho và biến động' : 'Xem tồn kho' })
  }
  if (permissions.includes('STOCKTAKE_READ') || permissions.includes('STOCKTAKE_CREATE')) {
    links.push({ target: 'stocktake', label: 'Kiểm kê tồn kho' })
  }
  if (permissions.includes('ADJUSTMENT_READ') || permissions.includes('ADJUSTMENT_APPROVE')) {
    links.push({ target: 'adjustments', label: 'Điều chỉnh tồn kho' })
  }
  if (permissions.includes('PRODUCT_READ')) {
    links.push({ target: 'products', label: 'Sản phẩm' })
  }
  if (permissions.includes('CUSTOMER_READ')) {
    links.push({ target: 'customers', label: 'Khách hàng' })
  }
  if (permissions.includes('REPORT_REVENUE_READ') || permissions.includes('REPORT_SALES_READ')) {
    links.push({ target: 'reports', label: 'Báo cáo' })
  }
  if (permissions.includes('EMPLOYEE_READ')) {
    links.push({ target: 'employees', label: 'Quản lý nhân viên' })
  }
  return links
}

function visibleMetrics(role, metrics) {
  if (role === 'admin') {
    return metrics.filter(([label]) => ['Tổng nhân viên', 'Nhân viên hoạt động', 'Nhân viên đã khóa', 'Phân bố vai trò'].includes(label))
  }
  if (role === 'manager') {
    return metrics.filter(([label]) => ['Doanh thu ròng hôm nay', 'Còn phải thu', 'SKU tồn thấp',
      'Điều chỉnh chờ duyệt'].includes(label))
  }
  if (role === 'sales') {
    return metrics.filter(([label]) => Object.values(statusLabels).includes(label)
      || label === 'Còn phải thu' || label === 'Phiếu trả hàng chờ xác nhận')
  }
  if (role === 'warehouse') return [
    ...metrics.filter(([label]) => label === 'SKU hết hàng' || label === 'Phiếu nhập chờ xác nhận'),
    ...metrics.filter(([label]) => label === 'Kiểm kê đang mở' || label === 'Đề xuất điều chỉnh của tôi'),
  ]
  return metrics
}

function OrderStatusChart({ rows }) {
  const max = Math.max(1, ...rows.map(([, , , , count]) => count ?? 0))
  return <Card className="dashboard-order-chart" aria-labelledby="dashboard-order-chart-title">
    <h2 id="dashboard-order-chart-title">Đơn bán theo trạng thái</h2>
    <p className="csm-muted dashboard-order-period">Toàn thời gian · trong phạm vi tài khoản</p>
    <ul>{rows.map(([label, value, , , count]) => <li key={label}>
      <span>{label}</span>
      {count == null ? <span className="csm-muted">{value}</span> : <>
        <meter data-status={Object.keys(statusLabels).find(key => statusLabels[key] === label)} aria-label={label} min={0} max={max} value={count} />
        <strong>{value}</strong>
      </>}
    </li>)}</ul>
  </Card>
}

export function DashboardPage({ permissions = [], overviewAccess, clients = defaultClients }) {
  const profile = useMemo(() => dashboardFor(permissions), [permissions])
  const quickLinks = useMemo(() => quickLinksFor(permissions), [permissions])
  const [state, setState] = useState(null)
  const [attempt, retry] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    const options = { signal: controller.signal }
    const tasks = []
    const add = (label, work, read, detail, destination, countForChart) =>
      tasks.push(Promise.resolve(work).then(value => [label, read(value), detail, destination, countForChart?.(value)])
        .catch(() => [label, 'Không tải được', detail, destination]))
    setState(null)

    if (permissions.includes('EMPLOYEE_READ')) {
      const active = clients.staff.list({ active: 'true' }, options)
      const locked = clients.staff.list({ active: 'false' }, options)
      add('Tổng nhân viên', Promise.all([active, locked]),
        ([a, b]) => formatQuantity(BigInt(a.totalElements) + BigInt(b.totalElements)), 'Tất cả tài khoản')
      add('Nhân viên hoạt động', active, value => formatQuantity(value.totalElements), 'Tài khoản đang hoạt động')
      add('Nhân viên đã khóa', locked, value => formatQuantity(value.totalElements), 'Tài khoản bị khóa')
    }
    if (permissions.includes('ROLE_READ') && permissions.includes('PERMISSION_READ')) {
      add('Phân bố vai trò', clients.directory.read(options),
        value => value.roles.map(role => [({ ADMIN: 'Quản trị viên', MANAGER: 'Quản lý', SALES_STAFF: 'Nhân viên bán hàng', WAREHOUSE_STAFF: 'Nhân viên kho' })[role.code] ?? role.name, role.memberCount]),
        'Số nhân viên theo vai trò')
    }
    if (overviewAccess === true) {
      add('Sản phẩm / Khách hàng', clients.reports.getOverview(options),
        value => `${formatQuantity(value.products.total)} / ${formatQuantity(value.customers.total)}`,
        'Tổng số sản phẩm / khách hàng')
      add('SKU tồn thấp', clients.reports.getInventory({ size: 1 }, options),
        value => formatQuantity(value.summary.lowStockSkus), 'SKU dưới hoặc bằng mức tồn tối thiểu')
    }
    if (permissions.includes('REPORT_REVENUE_READ') && permissions.includes('REPORT_SALES_READ')) {
      add('Doanh thu ròng hôm nay',
        clients.reports.getRevenue({ fromDate: today(), toDate: today(), size: 1 }, options),
        value => formatVnd(value.summary.netRevenue), 'Theo ngày Việt Nam')
    }
    if (permissions.includes('PAYMENT_READ')) {
      add('Còn phải thu', clients.request('/api/v1/dashboard/debt', options),
        value => formatVnd(value.outstandingAmount), 'Số dư hiện tại trong phạm vi tài khoản')
    }
    if (permissions.includes('ADJUSTMENT_APPROVE') && permissions.includes('ADJUSTMENT_READ')) {
      add('Điều chỉnh chờ duyệt', clients.request('/api/v1/dashboard/pending-adjustments', options),
        value => formatQuantity(value.totalElements), 'Đề xuất đang chờ quyết định')
    }
    if (permissions.includes('SALE_READ')) {
      for (const status of Object.keys(statusLabels)) {
        add(statusLabels[status], clients.sales.list({ status, size: 1 }, options),
          value => formatQuantity(value.totalElements), 'Toàn thời gian trong phạm vi tài khoản', undefined, value => value.totalElements)
      }
    }
    if (permissions.includes('RETURN_READ')) {
      add('Phiếu trả hàng chờ xác nhận', clients.request('/api/v1/returns?status=DRAFT&page=0&size=1', options),
        value => formatQuantity(value.totalElements), 'Phiếu nháp chờ quản lý xác nhận')
    }
    if (permissions.includes('INVENTORY_READ')) {
      const warehouse = permissions.includes('PURCHASE_CREATE')
      add(warehouse ? 'SKU hết hàng' : 'SKU trong kho',
        clients.inventory.getBalances({ filter: warehouse ? 'OUT' : 'ALL', size: 1 }, options),
        value => formatQuantity(value.totalElements),
        warehouse ? 'Sản phẩm hiện có số lượng bằng không' : 'Tổng SKU đang được quản lý')
    }
    if (permissions.includes('PURCHASE_CREATE')) {
      add('Phiếu nhập chờ xác nhận', clients.purchase.list({ status: 'DRAFT', size: 1 }, options),
        value => formatQuantity(value.totalElements), 'Phiếu nhập đang ở trạng thái nháp')
    }
    if (permissions.includes('STOCKTAKE_READ')) {
      add('Kiểm kê đang mở', clients.request('/api/v1/dashboard/open-stocktakes', options),
        value => formatQuantity(value.totalElements), 'Phiếu đang ở trạng thái kiểm kê', 'stocktake')
    }
    if (permissions.includes('ADJUSTMENT_READ')) {
      add('Đề xuất điều chỉnh của tôi', clients.request('/api/v1/dashboard/my-adjustments', options),
        value => formatQuantity(value.totalElements), 'Đề xuất điều chỉnh bạn đã tạo', 'adjustments')
    }

    Promise.all(tasks).then(rows => {
      if (!controller.signal.aborted) setState(rows)
    })
    return () => controller.abort()
  }, [clients, permissions, overviewAccess, attempt])

  const metrics = state ? visibleMetrics(profile.key, state) : null
  const orderStatuses = profile.key === 'manager'
    ? (state ?? []).filter(([label]) => Object.values(statusLabels).includes(label)) : []
  return <section className={`dashboard dashboard--${profile.key}`}>
    <header className="dashboard-heading">
      <div>
        <div className="dashboard-eyebrow-row">
          <p className="dashboard-eyebrow">TỔNG QUAN CỬA HÀNG</p>
          <span className="dashboard-role-pill">{profile.roleLabel}</span>
        </div>
        <h1 id="page-title">{profile.title}</h1>
        <p>{profile.description}</p>
      </div>
      <div className="dashboard-heading-actions">
        {profile.key === 'admin' && <Button variant="primary" onClick={() => navigateTo('employees')}>
          Quản lý nhân viên
        </Button>}
        <Button variant="secondary" loading={!metrics} onClick={() => retry(value => value + 1)}>Làm mới</Button>
      </div>
    </header>

    {!metrics ? <Card className="dashboard-loading"><LoadingState label="Đang tải số liệu…" /></Card>
      : metrics.length === 0 ? <Card className="dashboard-empty">
        <EmptyState
          title="Chưa có số liệu tổng quan"
          description="Tài khoản chưa có quyền xem các dữ liệu tổng quan hiện tại."
        />
      </Card>
        : <div className="dashboard-grid">
          {metrics.map(([label, value, detail, destination]) => <Card
            className={`dashboard-metric${destination ? ' dashboard-shortcut' : ''}${value === 'Không tải được' ? ' dashboard-metric--failed' : ''}`}
            key={label}>
            <p className="dashboard-metric-label">{label}</p>
            {Array.isArray(value) ? <dl className="dashboard-role-counts">
              {value.map(([name, count]) => <div key={name}><dt>{name}</dt><dd>{count == null ? '—' : formatQuantity(count)}</dd></div>)}
            </dl> : <p className="dashboard-metric-value">{value}</p>}
            <p className="dashboard-metric-detail">{detail}</p>
            {destination && <Button variant="ghost" onClick={() => navigateTo(destination)}>Mở danh sách</Button>}
          </Card>)}
        </div>}

    {orderStatuses.length > 0 && <OrderStatusChart rows={orderStatuses} />}

    {quickLinks.length > 0 && (
      <Card className="dashboard-quick-panel">
        <div className="dashboard-quick-header">
          <h2>Truy cập nhanh</h2>
        </div>
        <div className="dashboard-quick-links">
          {quickLinks.map(link => (
            <Button key={link.target} variant="secondary" onClick={() => navigateTo(link.target)}>
              {link.label}
            </Button>
          ))}
        </div>
      </Card>
    )}
  </section>
}
