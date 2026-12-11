import assert from 'node:assert/strict'
import { after,afterEach,before,beforeEach,test } from 'node:test'
import { JSDOM } from 'jsdom'
import { createServer } from 'vite'
import { act,createElement } from 'react'
let server,dom,root,host,Inbox,TextInput,createRoot
before(async () => {
 dom=new JSDOM('<body></body>',{url:'http://localhost'})
 globalThis.window=dom.window;globalThis.document=dom.window.document;globalThis.IS_REACT_ACT_ENVIRONMENT=true
 ;({createRoot}=await import('react-dom/client'))
 server=await createServer({server:{middlewareMode:true,hmr:false,ws:false},appType:'custom'})
 Inbox=(await server.ssrLoadModule('/src/features/sales/ReturnInbox.jsx')).ReturnInbox
 TextInput=(await server.ssrLoadModule('/src/components/ui/TextInput.jsx')).TextInput
})
beforeEach(()=>{host=document.body.appendChild(document.createElement('div'));root=createRoot(host)})
afterEach(async()=>{await act(async()=>root.unmount());host.remove()})
after(async()=>{await server.close();dom.window.close()})
const permissions=['RETURN_READ','RETURN_CONFIRM']
const row={id:'21',returnNo:'RT-LONG-EXACT',orderId:'7',orderNo:'SALE-LONG-EXACT',status:'DRAFT',createdBy:'Nhân viên bán hàng',createdAt:'2026-12-11T02:00:00Z'}
const render=props=>act(async()=>root.render(createElement(Inbox,{permissions,...props})))
const click=node=>act(async()=>node.click())
const toggle=()=>host.querySelector('.return-inbox-toggle')
const filter=value=>act(async()=>{const select=host.querySelector('select');select.value=value;select.dispatchEvent(new window.Event('change',{bubbles:true}))})

test('Inbox uses exact DRAFT totals, server pagination, status filters and explicit order/return IDs',async()=>{
 const calls=[],opened=[]
 const request=async url=>{const q=Object.fromEntries(new URL(url,'http://localhost').searchParams);calls.push(q);return {items:q.size==='1'?[]:[{...row,status:q.status||'CANCELLED'}],page:Number(q.page),size:Number(q.size),totalElements:q.status==='DRAFT'?21:1,totalPages:q.size==='1'?21:q.status==='DRAFT'?2:1}}
 await render({request,onOpen:(...ids)=>opened.push(ids)})
 assert.equal(calls.length,0)
 await click(toggle())
 assert.deepEqual(calls[0],{status:'DRAFT',page:'0',size:'20'})
 assert.equal(host.querySelector('.return-inbox-count').textContent,'21')
 assert.equal(host.querySelectorAll('tbody tr').length,1)
 await click([...host.querySelectorAll('button')].find(n=>n.textContent==='Trang sau'))
 assert.equal(calls.at(-1).page,'1')
 for(const status of ['CONFIRMED','CANCELLED','']){
  await filter(status)
  assert.equal(calls.at(-2).status,status);assert.equal(calls.at(-2).page,'0')
  assert.deepEqual(calls.at(-1),{status:'DRAFT',page:'0',size:'1'})
  assert.equal(host.querySelector('.return-inbox-count').textContent,'21')
  assert.match(host.querySelector('tbody').textContent,/SALE-LONG-EXACT/)
 }
 await click([...host.querySelectorAll('button')].find(n=>n.textContent==='Mở đơn'))
 assert.deepEqual(opened,[['7','21']])
 const count=calls.length;await click(toggle());assert.equal(calls.length,count)
 assert.equal(toggle().getAttribute('aria-expanded'),'false')
})

test('Inbox refreshes exact pending count after transitions and supports empty/error recovery',async()=>{
 let total=1,fail=false
 const request=async url=>{if(fail)throw {status:503};const q=new URL(url,'http://localhost').searchParams;return {items:[],page:Number(q.get('page')),size:Number(q.get('size')),totalElements:total,totalPages:total?1:0}}
 await render({request,refreshKey:0});await click(toggle())
 assert.equal(host.querySelector('.return-inbox-count').textContent,'1')
 total=0;await render({request,refreshKey:1})
 assert.match(host.textContent,/Không có phiếu trả hàng chờ xác nhận./)
 assert.equal(host.querySelector('.return-inbox-count').textContent,'0')
 fail=true;await render({request,refreshKey:2});assert.ok(host.querySelector('[role=alert]'))
 fail=false;await click([...host.querySelectorAll('button')].find(n=>n.textContent==='Thử lại'))
 assert.equal(host.querySelector('[role=alert]'),null)
})

test('Inbox requires both existing permissions and never requests data for denied roles',async()=>{
 const request=()=>assert.fail('forbidden request')
 for(const permissions of [[],['RETURN_READ'],['RETURN_CONFIRM']]){
  await render({permissions,request});assert.equal(host.querySelector('section'),null)
 }
})

test('date hints display the approved mm/dd/yyyy label without changing input values',async()=>{
 await act(async()=>root.render(createElement('div',null,...['date','datetime-local','text'].map(type=>createElement(TextInput,{key:type,type,label:type,value:type==='date'?'2026-12-11':type==='datetime-local'?'2026-12-11T09:30':'text',readOnly:true})))))
 assert.equal(host.querySelectorAll('.csm-date-format').length,2)
 assert.deepEqual([...host.querySelectorAll('.csm-date-format')].map(node=>node.textContent.trim()), ['(mm/dd/yyyy)', '(mm/dd/yyyy)'])
 assert.equal(host.querySelector('input[type=date]').value,'2026-12-11')
 assert.equal(host.querySelector('input[type=datetime-local]').value,'2026-12-11T09:30')
})
