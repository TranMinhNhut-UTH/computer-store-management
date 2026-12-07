import { createApiTransport } from '../../api/client.js'
import { useEffect, useState } from 'react'
import { staffClient } from '../../api/staff.js'
import { directoryClient } from '../../api/directory.js'
import { salesClient } from '../../api/sales.js'
import { reportsClient } from '../../api/reports.js'
import { inventoryClient } from '../../api/inventory.js'
import { Card } from '../../components/ui/Card.jsx'
import { Button } from '../../components/ui/Button.jsx'
import { formatVnd, formatQuantity } from '../../format/display.js'
const defaultClients={staff:staffClient,directory:directoryClient,sales:salesClient,reports:reportsClient,inventory:inventoryClient,request:(...args)=>createApiTransport()(...args)}
const today=()=>new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Ho_Chi_Minh',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date())
export function DashboardPage({permissions=[],overviewAccess,clients=defaultClients}){
 const [state,setState]=useState(null);const [attempt,retry]=useState(0)
 useEffect(()=>{const c=new AbortController();const options={signal:c.signal};const tasks=[];const add=(label,work,read)=>tasks.push(work.then(x=>[label,read(x)]));setState(null)
 if(permissions.includes('EMPLOYEE_READ')){add('Nhân viên hoạt động',clients.staff.list({active:'true'},options),x=>String(x.totalElements));add('Nhân viên đã khóa',clients.staff.list({active:'false'},options),x=>String(x.totalElements))}
 if(permissions.includes('ROLE_READ')&&permissions.includes('PERMISSION_READ'))add('Phân bố vai trò',clients.directory.read(options),x=>x.roles.map(r=>`${r.code}: ${r.memberCount??'chưa có thống kê'}`).join(' · '))
 if(overviewAccess===true){add('Sản phẩm / Khách hàng',clients.reports.getOverview(options),x=>`${x.products.total} / ${x.customers.total}`);add('SKU tồn thấp',clients.reports.getInventory({size:1},options),x=>String(x.summary.lowStockSkus))}
 if(permissions.includes('REPORT_REVENUE_READ')&&permissions.includes('REPORT_SALES_READ'))add('Doanh thu ròng hôm nay',clients.reports.getRevenue({fromDate:today(),toDate:today(),size:1},options),x=>formatVnd(x.summary.netRevenue))
 if(permissions.includes('PAYMENT_READ'))add('Còn phải thu',clients.request('/api/v1/dashboard/debt',options),x=>formatVnd(x.outstandingAmount))
 if(permissions.includes('ADJUSTMENT_APPROVE')&&permissions.includes('ADJUSTMENT_READ'))add('Điều chỉnh chờ duyệt',clients.request('/api/v1/dashboard/pending-adjustments',options),x=>String(x.totalElements))
 if(permissions.includes('SALE_READ'))for(const status of ['DRAFT','CONFIRMED','COMPLETED','CANCELLED'])add({DRAFT:'Đơn nháp',CONFIRMED:'Đơn đã xác nhận',COMPLETED:'Đơn hoàn tất',CANCELLED:'Đơn đã hủy'}[status],clients.sales.list({status,size:1},options),x=>String(x.totalElements))
 if(permissions.includes('INVENTORY_READ'))add('SKU trong kho',clients.inventory.getBalances({size:1},options),x=>String(x.totalElements))
 Promise.allSettled(tasks).then(rows=>{if(!c.signal.aborted)setState(rows.map((r,i)=>r.status==='fulfilled'?r.value:[`Mục ${i+1}`,'Không tải được dữ liệu']))});return()=>c.abort()
 },[permissions,overviewAccess,attempt,clients])
 return <section><h1 id="page-title">Tổng quan</h1><p>Số liệu trong phạm vi quyền của bạn; đơn bán được server lọc theo người lập.</p>{!state?<p role="status">Đang tải tổng quan…</p>:<div className="dashboard-cards">{state.map(([label,value])=><Card key={label}><h2>{label}</h2><p>{value}</p></Card>)}{!state.length&&<p>Tài khoản chưa có quyền xem các dữ liệu tổng quan hiện tại.</p>}</div>}<Button variant="secondary" onClick={()=>retry(v=>v+1)}>Làm mới tổng quan</Button></section>
}
