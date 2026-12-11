import assert from 'node:assert/strict'
import {before,after,beforeEach,afterEach,test} from 'node:test'
import {JSDOM} from 'jsdom'
import {createServer} from 'vite'
import {createElement,act} from 'react'
let dom,server,root,container,createRoot,SuccessNotice,SearchSelect,Dashboard,ReactivateAction,SalesPage
before(async()=>{dom=new JSDOM('<html><body></body></html>',{url:'http://localhost:5173/sales'});for(const n of ['window','document','HTMLElement'])Object.defineProperty(globalThis,n,{configurable:true,value:dom.window[n]});globalThis.IS_REACT_ACT_ENVIRONMENT=true;globalThis.fetch=async()=>{throw new Error('Live HTTP forbidden')};dom.window.HTMLDialogElement.prototype.showModal=function(){this.setAttribute('open','')};dom.window.HTMLDialogElement.prototype.close=function(){this.removeAttribute('open')};({createRoot}=await import('react-dom/client'));server=await createServer({server:{middlewareMode:true,hmr:false},appType:'custom'});SuccessNotice=(await server.ssrLoadModule('/src/components/ui/SuccessNotice.jsx')).SuccessNotice;SearchSelect=(await server.ssrLoadModule('/src/components/ui/SearchSelect.jsx')).SearchSelect;Dashboard=(await server.ssrLoadModule('/src/features/dashboard/DashboardPage.jsx')).DashboardPage;ReactivateAction=(await server.ssrLoadModule('/src/components/ui/ReactivateAction.jsx')).ReactivateAction;SalesPage=(await server.ssrLoadModule('/src/features/sales/SalesPage.jsx')).SalesPage})
beforeEach(()=>{container=document.body.appendChild(document.createElement('div'));root=createRoot(container)})
afterEach(async()=>{await act(async()=>root.unmount());container.remove()});after(async()=>{await server.close();dom.window.close()})
const render=async(Component,props)=>{await act(async()=>root.render(createElement(Component,props)))}
const click=async node=>{assert.ok(node);await act(async()=>node.click())}
const button=text=>[...container.querySelectorAll('button')].find(x=>!x.closest('[hidden]')&&x.textContent===text)
const choose=async(label,value)=>{const l=[...container.querySelectorAll('label')].find(x=>x.textContent===label);await click(document.getElementById(l.htmlFor));await click(container.querySelector(`[role=option][data-value="${value}"]`))}
const page={items:[],page:0,size:20,totalElements:0,totalPages:0,allowedActions:[]}
test('Success notice expires at four seconds and is dismissible',async t=>{
 t.mock.timers.enable({apis:['setTimeout']});await render(SuccessNotice,{children:'Đã lưu'});assert.match(container.textContent,/Đã lưu/);await act(async()=>t.mock.timers.tick(3999));assert.ok(container.querySelector('[role=status]'));await act(async()=>t.mock.timers.tick(1));assert.equal(container.textContent,'');await render(SuccessNotice,{children:'Đã lưu tiếp'});await click(container.querySelector('[aria-label="Đóng thông báo"]'));assert.equal(container.textContent,'');t.mock.timers.reset()
})
test('Search selector reaches pages after the first 100 without preloading all records',async()=>{
 const calls=[];let selected;const client={async list(q){calls.push(q);return {...page,page:q.page,totalElements:121,totalPages:7,items:[{id:String(q.page+1),name:'Trang '+q.page}]}}};await render(SearchSelect,{label:'Sản phẩm',client,value:'',onChange:x=>selected=x});await click(container.querySelector('.csm-selector > button'));for(let i=0;i<6;i++)await click(button('Trang sau'));await click(container.querySelector('[data-value="7"]'));assert.equal(selected,'7');assert.deepEqual(calls.map(x=>x.page),[0,1,2,3,4,5,6]);assert.ok(calls.every(x=>x.size===20))
})
test('Dashboard only requests authorized aggregate/metadata APIs',async()=>{
 const calls=[];const blocked=async()=>{throw new Error('Forbidden endpoint')};const clients={staff:{list:blocked},directory:{read:blocked},reports:{getOverview:blocked,getInventory:blocked,getRevenue:blocked},inventory:{getBalances:blocked},sales:{async list(q){calls.push(q);return {...page,totalElements:q.status==='COMPLETED'?24:2}}},async request(url){assert.equal(url,'/api/v1/dashboard/debt');return {outstandingAmount:'9007199254740993'}}};await render(Dashboard,{permissions:['SALE_READ','PAYMENT_READ'],clients});assert.equal(calls.length,4);assert.ok(calls.every(q=>q.size===1));assert.match(container.textContent,/24/);assert.match(container.textContent,/9\.007\.199\.254\.740\.993/)
})
test('Warehouse dashboard shows stocktake and own adjustment counts',async()=>{
 const calls=[];const clients={async request(url){calls.push(url);return {totalElements:url.endsWith('open-stocktakes')?3:2}}}
 await render(Dashboard,{permissions:['PURCHASE_READ','STOCKTAKE_READ','ADJUSTMENT_READ'],clients})
 assert.deepEqual(calls,['/api/v1/dashboard/open-stocktakes','/api/v1/dashboard/my-adjustments'])
 assert.match(container.textContent,/Kiểm kê đang mở\s*3/)
 assert.match(container.textContent,/Đề xuất điều chỉnh của tôi\s*2/)
 assert.equal([...container.querySelectorAll('button')].filter(node=>node.textContent==='Mở danh sách').length,2)
})
test('Manager dashboard charts exact order counts and distinguishes an unavailable status', async () => {
 const clients = {
  reports: { async getRevenue() { return { summary: { netRevenue: '345000' } } } },
  sales: { async list({ status }) {
   if (status === 'CANCELLED') throw { status: 503 }
   return { ...page, totalElements: status === 'DRAFT' ? 1200 : 2 }
  } },
 }
 await render(Dashboard, { permissions: ['REPORT_REVENUE_READ', 'REPORT_SALES_READ', 'SALE_READ'], clients })
 const chart = container.querySelector('.dashboard-order-chart')
 assert.equal(chart.querySelector('meter[aria-label="Đơn nháp"]').value, 1200)
 assert.match(chart.textContent, /1\.200/)
 assert.match(chart.textContent, /Đơn đã hủyKhông tải được/)
 assert.equal(chart.querySelector('meter[aria-label="Đơn đã hủy"]'), null)
})
test('Reactivate requires server capability and explicit confirmation',async()=>{
 let writes=0;const record={id:'4',active:false,code:'TEST'};const client={async reactivate(id){assert.equal(id,'4');writes++}};await render(ReactivateAction,{record,allowed:false,client,onDone(){}});assert.equal(container.textContent,'');await render(ReactivateAction,{record,allowed:true,client,onDone(){}});await click(button('Kích hoạt lại'));assert.equal(writes,0);await click(button('Xác nhận kích hoạt lại'));assert.equal(writes,1)
})
test('Multi-line draft failure resumes existing document and reconciles committed lines',async()=>{
 const products=[{id:'1',sku:'A',name:'Sản phẩm A',sellingPrice:'9007199254740993'},{id:'2',sku:'B',name:'Sản phẩm B',sellingPrice:'100'}];let creates=0,fail=true;let draft={id:'90',orderNo:'SAL-TEST',status:'DRAFT',items:[],totalAmount:'0',createdBy:'sales',createdAt:'2026-12-08T00:00:00Z',allowedActions:['SALE_UPDATE']};const client={async list(){return {...page,allowedActions:['SALE_CREATE']}},async create(){creates++;return draft},async detail(){return draft},async addItem(id,line){if(line.productId==='2'&&fail){fail=false;throw {status:409}}draft={...draft,items:[...draft.items,{id:line.productId,productId:line.productId,sku:line.productId,productName:'Test',quantity:line.quantity,unitPrice:'100',lineTotal:'100'}]};return draft}};await render(SalesPage,{permissions:['SALE_CREATE'],client,customersApi:{async list(){return page}},productsApi:{async list(){return {...page,items:products,totalElements:2,totalPages:1}}}});await click(button('Tạo đơn bán'));await choose('Sản phẩm','1');await click(button('Thêm vào đơn nháp'));await choose('Sản phẩm','2');await click(button('Thêm vào đơn nháp'));assert.match(container.textContent,/9\.007\.199\.254\.741\.093/);await click(button('Tạo đơn nháp'));assert.equal(creates,1);assert.equal(draft.items.length,1);assert.match(container.textContent,/Thử lại đối chiếu/);await click(button('Tạo đơn nháp'));assert.equal(creates,1);assert.equal(draft.items.length,2);assert.ok(container.querySelector('.sales-workspace'));assert.equal(container.querySelector('dialog'),null)
})
test('Vietnam date boundaries and money preserve exact values',async()=>{const {formatVnd,vietnamLocalToUtc}=await server.ssrLoadModule('/src/format/display.js');assert.equal(vietnamLocalToUtc('2026-12-08T00:00'),'2026-12-07T17:00:00.000');assert.equal(formatVnd('9007199254740993'),'9.007.199.254.740.993 ₫')})
