import { writeFileSync } from 'node:fs'

const folders = []
let folder
const section = name => { folder = { name, item: [] }; folders.push(folder) }
const save = (field, variable = field) => `pm.collectionVariables.set('${variable}', j.${field});`
function request(name, method, path, status = 200, body, checks = '', headers = {}) {
  const expected = Array.isArray(status) ? status : [status]
  const script = `pm.test('HTTP ${expected.join('|')}', () => pm.expect(${JSON.stringify(expected)}).to.include(pm.response.code));
if (${JSON.stringify(expected)}.includes(pm.response.code) && pm.response.text() && (pm.response.headers.get('Content-Type') || '').includes('json')) {
 const j = pm.response.json();
 pm.test('No credential/session projection', () => {const text=pm.response.text(); pm.expect(!text.includes('passwordHash') && !text.includes('sessionVersion') && !text.includes(pm.environment.get('testPassword'))).to.eql(true);});
 ${checks}
}`
  folder.item.push({ name, request: { method, url: '{{baseUrl}}' + path,
    header: Object.entries({ ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers }).map(([key, value]) => ({ key, value })),
    ...(body === undefined ? {} : { body: { mode: 'raw', raw: JSON.stringify(body, null, 2), options: { raw: { language: 'json' } } } }) },
    event: [{ listen: 'test', script: { type: 'text/javascript', exec: script.split('\n') } }] })
}
function login(role) {
  request('Login ' + role, 'POST', '/api/v1/auth/login', 200,
    { username: '{{' + role + 'Username}}', password: '{{testPassword}}' },
    `pm.test('Authenticated identity',()=>pm.expect(j.username).to.eql(pm.collectionVariables.get('${role}Username') || pm.environment.get('${role}Username')));`)
}
const eq = (field, value) => `pm.test('${field} = ${value}',()=>pm.expect(j.${field}).to.eql(${JSON.stringify(value)}));`
const state = value => eq('status', value)
const page = `pm.test('Pagination contract',()=>{for(const k of ['items','page','size','totalElements','totalPages']) pm.expect(j).to.have.property(k);pm.expect(j.page).to.eql(0);pm.expect(j.size).to.eql(20);});`
const info = { sku: '{{runId}}-SKU', name: 'API Product', categoryId: '{{categoryId}}', minStockLevel: '1' }
const salePath = '/api/v1/sales-orders/{{saleId}}'
const payHeaders = { 'Idempotency-Key': '{{paymentKey}}' }
const amountCheck = (paid, outstanding) => eq('paidAmount', paid) + eq('outstandingAmount', outstanding)

section('01 Authentication and Staff')
request('Reset session for repeatable run', 'POST', '/api/v1/auth/logout', [204, 401])
request('Anonymous health', 'GET', '/api/health')
request('Anonymous identity denied', 'GET', '/api/v1/auth/me', 401)
request('Anonymous Sales denied', 'GET', '/api/v1/sales-orders', 401)
login('admin')
request('Admin identity', 'GET', '/api/v1/auth/me')
request('Admin Staff list', 'GET', '/api/v1/employees', 200, undefined, page)
request('Create separate Sales actor through Staff API', 'POST', '/api/v1/employees', 201,
  { username: '{{otherSalesUsername}}', fullName: 'API separate Sales', password: '{{testPassword}}', roles: ['SALES_STAFF'], email: '{{otherSalesUsername}}@api.example.invalid', phone: '0900000000' }, save('id', 'otherActorId'))
request('Edit Staff', 'PUT', '/api/v1/employees/{{otherActorId}}', 200,
  { fullName: 'API updated Sales', email: '{{otherSalesUsername}}@api.example.invalid', phone: '0900000000' },
  eq('fullName', 'API updated Sales') + `pm.test('Staff email preserved',()=>pm.expect(j.email).to.eql(pm.variables.replaceIn('{{otherSalesUsername}}@api.example.invalid')));` + eq('phone', '0900000000'))
request('Lock Staff', 'POST', '/api/v1/employees/{{otherActorId}}/lock', 200, undefined, eq('active', false))
request('Unlock Staff', 'POST', '/api/v1/employees/{{otherActorId}}/unlock', 200, undefined, eq('active', true))
request('Admin Sales denied', 'GET', '/api/v1/sales-orders', 403)
request('Admin Payment denied', 'GET', '/api/v1/sales-orders/1/payments', 403)

section('02 Manager Catalog and Partners')
login('manager')
request('Manager cannot manage Staff', 'GET', '/api/v1/employees', 403)
request('Manager capabilities', 'GET', '/api/v1/auth/ui-capabilities', 200, undefined,
  `pm.test('Approved payment/report capabilities',()=>{for(const p of ['PAYMENT_READ','PAYMENT_CREATE','RETURN_CONFIRM','REPORT_REVENUE_READ','REPORT_SALES_READ']) pm.expect(j.permissions).to.include(p);});`)
request('Reports baseline', 'GET', '/api/v1/reports/revenue?fromDate={{today}}&toDate={{today}}', 200, undefined,
  `pm.collectionVariables.set('baseline',JSON.stringify(j.summary));`)
request('Category list', 'GET', '/api/v1/categories', 200, undefined, page)
request('Create Category', 'POST', '/api/v1/categories', 201, { code: '{{runId}}-CAT', name: 'API Category' }, save('id', 'categoryId'))
request('Duplicate Category rejected', 'POST', '/api/v1/categories', 409, { code: '{{runId}}-CAT', name: 'Duplicate' })
request('Edit Category', 'PUT', '/api/v1/categories/{{categoryId}}', 200, { code: '{{runId}}-CAT', name: 'API Category updated' })
request('Product list', 'GET', '/api/v1/products', 200, undefined, page)
request('Create Product with atomic zero balance', 'POST', '/api/v1/products', 201, { information: info, sellingPrice: '1000' }, save('id', 'productId'))
request('Product info update', 'PUT', '/api/v1/products/{{productId}}', 200, info)
request('Product price update', 'PUT', '/api/v1/products/{{productId}}/price', 200, { sellingPrice: '1000' })
request('Product stock starts at zero', 'GET', '/api/v1/reports/inventory/products/{{productId}}', 200, undefined, eq('quantityOnHand', '0'))
request('Referenced Category cannot deactivate', 'POST', '/api/v1/categories/{{categoryId}}/deactivate', 409)
request('Create Supplier', 'POST', '/api/v1/suppliers', 201, { code: '{{runId}}-SUP', name: 'API Supplier' }, save('id', 'supplierId'))
request('Edit Supplier', 'PUT', '/api/v1/suppliers/{{supplierId}}', 200, { code: '{{runId}}-SUP', name: 'API Supplier updated' })
request('Supplier list', 'GET', '/api/v1/suppliers', 200, undefined, page)
request('Manager Customer read', 'GET', '/api/v1/customers', 200, undefined, page)
request('Manager Customer create denied', 'POST', '/api/v1/customers', 403, { code: '{{runId}}-NO', fullName: 'Denied' })

section('03 Sales draft and Customer validation')
login('sales')
request('Create Customer', 'POST', '/api/v1/customers', 201,
  { code: '{{runId}}-CUS', fullName: 'API Customer', email: 'api@example.test', notes: 'API contact' }, save('id', 'customerId'))
request('Customer partial update preserves omitted email', 'PUT', '/api/v1/customers/{{customerId}}', 200,
  { code: '{{runId}}-CUS', fullName: 'API Customer updated' })
request('Customer detail verifies preserved contact projection', 'GET', '/api/v1/customers/{{customerId}}', 200, undefined, eq('contact.email', 'api@example.test'))
request('Customer invalid email', 'PUT', '/api/v1/customers/{{customerId}}', 400,
  { code: '{{runId}}-CUS', fullName: 'API Customer', email: 'invalid' })
request('Sales cannot update Product price', 'PUT', '/api/v1/products/{{productId}}/price', 403, { sellingPrice: '1' })
request('Sales ledger denied', 'GET', '/api/v1/inventory/movements', 403)
request('Create own Sales draft', 'POST', '/api/v1/sales-orders', 201, { customerId: '{{customerId}}', notes: '{{runId}}' }, save('id', 'saleId') + state('DRAFT'))
request('Draft edit', 'PUT', salePath, 200, { customerId: '{{customerId}}', notes: 'API updated draft' })
request('Add Sales line', 'POST', salePath + '/items', 200, { productId: '{{productId}}', quantity: '2' },
  `pm.collectionVariables.set('saleItemId',j.items[0].id);` + eq('totalAmount', '2000'))
request('Invalid Sales quantity', 'POST', salePath + '/items', 400, { productId: '{{productId}}', quantity: '0' })
request('Insufficient stock fails closed', 'POST', salePath + '/confirm', 409)
request('Draft remains unchanged', 'GET', salePath, 200, undefined, state('DRAFT'))

section('04 Purchasing and Inventory')
login('warehouse')
request('Warehouse Sales denied', 'GET', '/api/v1/sales-orders', 403)
request('Warehouse Payment denied', 'GET', salePath + '/payments', 403)
request('Purchase list', 'GET', '/api/v1/purchases', 200, undefined, page)
request('Create Purchase', 'POST', '/api/v1/purchases', 201, { supplierId: '{{supplierId}}', notes: '{{runId}}' }, save('id', 'purchaseId'))
request('Purchase add stock line', 'POST', '/api/v1/purchases/{{purchaseId}}/items', 200,
  { productId: '{{productId}}', quantity: '10', unitCost: '500' }, eq('totalAmount', '5000'))
request('Confirm Purchase stock-in', 'POST', '/api/v1/purchases/{{purchaseId}}/confirm', 200, undefined, state('CONFIRMED'))
request('Repeat Purchase confirm conflict', 'POST', '/api/v1/purchases/{{purchaseId}}/confirm', 409)
request('Stock after Purchase is ten', 'GET', '/api/v1/reports/inventory/products/{{productId}}', 200, undefined, eq('quantityOnHand', '10'))
request('Warehouse balance list', 'GET', '/api/v1/inventory/balances', 200, undefined, page)
request('Warehouse ledger', 'GET', '/api/v1/inventory/movements?productId={{productId}}', 200, undefined,
  `pm.test('One purchase movement',()=>pm.expect(j.totalElements).to.eql(1));`)

section('05 Payment retry and cross-order Complete')
login('sales')
request('Confirm Sales stock-out', 'POST', salePath + '/confirm', 200, undefined, state('CONFIRMED'))
request('Repeat Sales confirm conflict', 'POST', salePath + '/confirm', 409)
request('[no-csrf] Payment mutation rejected', 'POST', salePath + '/payments', 403, { amount: '500', method: 'CASH' }, '', payHeaders)
request('[invalid-csrf] Payment mutation rejected', 'POST', salePath + '/payments', 403, { amount: '500', method: 'CASH' }, '', payHeaders)
request('Collect partial payment', 'POST', salePath + '/payments', 201, { amount: '500', method: 'CASH' }, amountCheck('500', '1500'), payHeaders)
request('Same payment key replays', 'POST', salePath + '/payments', 200, { amount: '500', method: 'CASH' }, eq('replayed', true) + amountCheck('500', '1500'), payHeaders)
request('Same payment key different payload conflicts', 'POST', salePath + '/payments', 409, { amount: '501', method: 'CASH' }, '', payHeaders)
login('manager')
request('Manager cross-order detail', 'GET', salePath)
request('Manager reads partial balance', 'GET', salePath + '/payments', 200, undefined, amountCheck('500', '1500'))
request('Manager Complete with debt', 'POST', salePath + '/complete', 200, undefined, state('COMPLETED'))
request('Manager collects remaining payment', 'POST', salePath + '/payments', 201, { amount: '1500', method: 'CARD' }, amountCheck('2000', '0'), { 'Idempotency-Key': '{{secondPaymentKey}}' })
request('Overpayment rejected', 'POST', salePath + '/payments', 409, { amount: '1', method: 'CASH' }, '', { 'Idempotency-Key': '{{overPaymentKey}}' })

section('06 Returns ownership, refund and restock')
request('Manager creates cross-order Return', 'POST', salePath + '/returns', 201, { reason: 'Manager self-created no-restock return' }, save('id', 'managerReturnId'))
request('Manager Return line without restock', 'POST', salePath + '/returns/{{managerReturnId}}/items', 200,
  { salesOrderItemId: '{{saleItemId}}', quantity: '1', restockQuantity: '0' })
login('sales')
request('Sales cannot read another creator Return', 'GET', salePath + '/returns/{{managerReturnId}}', 403)
request('Sales cannot Confirm Return', 'POST', salePath + '/returns/{{managerReturnId}}/confirm', 403)
request('Sales creates own Return', 'POST', salePath + '/returns', 201, { reason: 'Sales proposal with restock' }, save('id', 'salesReturnId'))
request('Sales own Return line with restock', 'POST', salePath + '/returns/{{salesReturnId}}/items', 200,
  { salesOrderItemId: '{{saleItemId}}', quantity: '1', restockQuantity: '1' })
login('otherSales')
request('Cross-order detail denied', 'GET', salePath, 403)
request('Cross-order Payment denied', 'GET', salePath + '/payments', 403)
request('Cross-order Cancel denied', 'POST', salePath + '/cancel', 403, { reason: 'Must deny' })
request('Cross-order Returns denied', 'GET', salePath + '/returns', 403)
login('manager')
request('Manager confirms self-created Return', 'POST', salePath + '/returns/{{managerReturnId}}/confirm', 200, undefined, state('CONFIRMED'))
request('Manager confirms Sales Return', 'POST', salePath + '/returns/{{salesReturnId}}/confirm', 200, undefined, state('CONFIRMED'))
request('Duplicate Return conflict', 'POST', salePath + '/returns/{{salesReturnId}}/confirm', 409)
request('Full return payment balance', 'GET', salePath + '/payments', 200, undefined, amountCheck('0', '0'))
request('Restock differs from returned quantity', 'GET', '/api/v1/reports/inventory/products/{{productId}}', 200, undefined, eq('quantityOnHand', '9'))

section('07 Cancel with and without collected money')
login('sales')
for (const [label, variable, paid] of [['Unpaid', 'unpaidCancelId', false], ['Paid', 'paidCancelId', true]]) {
  const path = '/api/v1/sales-orders/{{' + variable + '}}'
  request(label + ' cancel draft', 'POST', '/api/v1/sales-orders', 201, {}, save('id', variable))
  request(label + ' cancel line', 'POST', path + '/items', 200, { productId: '{{productId}}', quantity: '1' })
  request(label + ' cancel confirm', 'POST', path + '/confirm')
  if (paid) request('Collect before cancellation', 'POST', path + '/payments', 201, { amount: '250', method: 'CASH' }, amountCheck('250', '750'), { 'Idempotency-Key': '{{cancelPaymentKey}}' })
  request(label + ' cancel atomic reversal/refund', 'POST', path + '/cancel', 200, { reason: 'API cancellation' }, state('CANCELLED'))
  request(label + ' cancellation balance', 'GET', path + '/payments', 200, undefined, amountCheck('0', null))
  request(label + ' duplicate cancel conflicts', 'POST', path + '/cancel', 409, { reason: 'Duplicate' })
}

section('08 Stocktake and Adjustment')
login('warehouse')
request('Start Stocktake', 'POST', '/api/v1/stocktakes', 201, { stocktakeNo: '{{runId}}-ST', productIds: ['{{productId}}'] }, save('id', 'stocktakeId') + state('IN_PROGRESS'))
request('Count one-unit variance', 'POST', '/api/v1/stocktakes/{{stocktakeId}}/items/{{productId}}/count', 200, { countedQuantity: '10' }, state('PENDING_APPROVAL'))
request('Propose Adjustment', 'POST', '/api/v1/adjustments/from-stocktakes/{{stocktakeId}}', 201,
  { adjustmentNo: '{{runId}}-ADJ', reason: 'API count variance' }, save('id', 'adjustmentId'))
request('Warehouse cannot Approve', 'POST', '/api/v1/adjustments/{{adjustmentId}}/approve', 403)
login('manager')
request('Manager approves Adjustment', 'POST', '/api/v1/adjustments/{{adjustmentId}}/approve', 200, undefined, state('APPROVED'))
request('Stocktake lifecycle completes', 'GET', '/api/v1/stocktakes/{{stocktakeId}}', 200, undefined, state('COMPLETED'))
request('Adjustment changed stock once', 'GET', '/api/v1/reports/inventory/products/{{productId}}', 200, undefined, eq('quantityOnHand', '10'))
request('Duplicate Approval conflicts', 'POST', '/api/v1/adjustments/{{adjustmentId}}/approve', 409)

section('09 Reports DEP-008 reconciliation and logout')
request('Reports overview', 'GET', '/api/v1/reports/overview')
request('Inventory ALL report', 'GET', '/api/v1/reports/inventory?filter=ALL', 200, undefined, page)
request('Inventory movement report', 'GET', '/api/v1/reports/inventory/movements?productId={{productId}}')
request('DEP-008 exact deltas from real writers', 'GET', '/api/v1/reports/revenue?fromDate={{today}}&toDate={{today}}', 200, undefined,
  `const base=JSON.parse(pm.collectionVariables.get('baseline')); const expected={grossRevenue:'2000',returnValue:'2000',netRevenue:'0',quantitySold:'2',quantityReturned:'2',netQuantity:'0'};
   for(const [field,delta] of Object.entries(expected)) pm.test('DEP-008 '+field+' delta '+delta,()=>pm.expect((BigInt(j.summary[field])-BigInt(base[field])).toString()).to.eql(delta));`)
request('Logout', 'POST', '/api/v1/auth/logout', 204)
request('Session no longer authenticated', 'GET', '/api/v1/auth/me', 401)

const pre = `
const base=pm.environment.get('baseUrl');
if(!new RegExp('^http://(127[.]0[.]0[.]1|localhost):[0-9]+$').test(base) || pm.environment.get('isolationAcknowledgement')!=='I_ACCEPT_ISOLATED_CSM_TEST_DB') { pm.execution.skipRequest(); throw new Error('Only explicitly acknowledged isolated local CSM is allowed'); }
if(!pm.environment.get('testPassword')) { pm.execution.skipRequest(); throw new Error('Supply the demo-only password privately at runtime'); }
if(pm.info.requestName==='Reset session for repeatable run'){
 pm.collectionVariables.set('runId','API'+pm.variables.replaceIn('{{$guid}}').replace(/-/g,'').slice(0,12).toUpperCase());
 pm.collectionVariables.set('otherSalesUsername','api-'+pm.collectionVariables.get('runId').toLowerCase());
 pm.collectionVariables.set('today',new Date(Date.now()+7*3600000).toISOString().slice(0,10));
 for(const name of ['paymentKey','secondPaymentKey','overPaymentKey','cancelPaymentKey']) pm.collectionVariables.set(name,pm.variables.replaceIn('{{$guid}}'));
}
if(!['GET','HEAD'].includes(pm.request.method) && !pm.info.requestName.includes('[no-csrf]')){
 pm.sendRequest(base+'/api/v1/auth/csrf',(error,response)=>{
  if(error || response.code!==200) { pm.execution.skipRequest(); throw new Error('CSRF negotiation failed'); }
  const csrf=response.json();
  pm.request.headers.upsert({key:csrf.headerName,value:pm.info.requestName.includes('[invalid-csrf]')?'invalid':csrf.token});
 });
}`
const collection = { info: { name: 'CSM V1 isolated API acceptance', schema: 'https://schema.getpostman.com/json/collection/v2.1.0/collection.json',
  description: 'Mutation suite for an explicitly verified isolated demo/test DB only. Cookies are managed by Postman/Newman; fresh XOR CSRF is negotiated for each mutation. No secrets are stored in this file.' },
event: [{ listen: 'prerequest', script: { type: 'text/javascript', exec: pre.trim().split('\n') } }], item: folders }
const values = { baseUrl: 'http://127.0.0.1:15174', isolationAcknowledgement: '', testPassword: '',
  adminUsername: 'admin.demo', managerUsername: 'manager.demo', salesUsername: 'sales.demo', warehouseUsername: 'warehouse.demo' }
writeFileSync(new URL('CSM.postman_collection.json', import.meta.url), JSON.stringify(collection, null, 2) + '\n')
writeFileSync(new URL('CSM-Demo.postman_environment.json', import.meta.url), JSON.stringify({ name: 'CSM isolated demo - supply password privately',
  values: Object.entries(values).map(([key, value]) => ({ key, value, type: key === 'testPassword' ? 'secret' : 'default', enabled: true })), _postman_variable_scope: 'environment' }, null, 2) + '\n')
console.log(`Generated ${folders.length} folders / ${folders.reduce((sum,f)=>sum+f.item.length,0)} requests; secrets empty.`)
