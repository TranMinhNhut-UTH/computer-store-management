import { useEffect, useState } from 'react'
import { createApiTransport, validateListPage } from '../../api/client.js'
import { DocumentCode } from '../../components/ui/DocumentCode.jsx'
import { RecordPagination } from '../../components/ui/RecordPagination.jsx'
import { Button } from '../../components/ui/Button.jsx'
const request=(...args)=>createApiTransport()(...args)
export function ReturnInbox({permissions,onOpen}){
 const [open,setOpen]=useState(false);const [status,setStatus]=useState('DRAFT');const [page,setPage]=useState(0);const [state,setState]=useState(null);const [attempt,retry]=useState(0)
 const allowed=permissions.includes('RETURN_READ')&&permissions.includes('RETURN_CONFIRM')
 useEffect(()=>{if(!open||!allowed)return;const c=new AbortController();setState(null);request(`/api/v1/returns?${new URLSearchParams({status,page,size:20})}`,{signal:c.signal}).then(data=>{validateListPage(data,page,20);if(!c.signal.aborted)setState({data})}).catch(error=>{if(!c.signal.aborted)setState({error})});return()=>c.abort()},[open,allowed,status,page,attempt])
 if(!allowed)return null
 return <section aria-label="Tra cứu phiếu trả hàng"><Button variant="secondary" onClick={()=>setOpen(!open)}>Phiếu trả hàng chờ xác nhận</Button>{open&&<><label>Trạng thái phiếu trả<select value={status} onChange={e=>{setStatus(e.target.value);setPage(0)}}><option value="DRAFT">Nháp chờ xử lý</option><option value="CONFIRMED">Đã xác nhận</option><option value="CANCELLED">Đã hủy</option><option value="">Tất cả</option></select></label>{!state?<p role="status">Đang tải phiếu trả…</p>:state.error?<p role="alert">Không tải được phiếu trả. <Button onClick={()=>retry(v=>v+1)}>Thử lại</Button></p>:<><ul>{state.data.items.map(x=><li key={x.id}><DocumentCode value={x.returnNo}/> · {x.createdBy} <Button variant="secondary" onClick={()=>onOpen(x.orderId)}>Mở đơn {x.orderNo}</Button></li>)}</ul>{!state.data.items.length&&<p>Không có phiếu trả phù hợp.</p>}<RecordPagination result={state.data} noun="phiếu trả" onPage={setPage}/></>}</>}</section>
}
