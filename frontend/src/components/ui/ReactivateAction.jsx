import { useRef, useState } from 'react'
import { Button } from './Button.jsx'
import { SuccessNotice } from './SuccessNotice.jsx'
import { CategoryDialog } from '../../features/categories/CategoryDialog.jsx'
export function ReactivateAction({ record, allowed, client, onDone, onBegin }) {
 const [open,setOpen]=useState(false);const [busy,setBusy]=useState(false);const [error,setError]=useState('');const [notice,setNotice]=useState('');const pending=useRef(false)
 if(record.active||!allowed)return null
 async function apply(){if(pending.current)return;pending.current=true;setBusy(true);setError('');try{await client.reactivate(record.id);setOpen(false);setNotice('Đã kích hoạt lại hồ sơ, giữ nguyên lịch sử.');onDone()}catch(e){setError(e.status===403?'Không có quyền kích hoạt lại.':e.status===409?'Trạng thái đã thay đổi hoặc danh mục sản phẩm chưa hoạt động.':'Không thể kích hoạt lại; hãy tải lại dữ liệu.')}finally{pending.current=false;setBusy(false)}}
 return <><Button variant="secondary" onClick={()=>{onBegin?.();setOpen(true)}}>Kích hoạt lại</Button>{notice&&<SuccessNotice>{notice}</SuccessNotice>}{open&&<CategoryDialog title="Xác nhận kích hoạt lại" titleId={`reactivate-${record.id}`} ready busy={busy} onClose={()=>{if(!pending.current)setOpen(false)}}><p>Kích hoạt lại {record.code??record.sku}? Giữ nguyên mã, lịch sử và tồn kho. Sản phẩm cần danh mục đang hoạt động.</p>{error&&<p role="alert">{error}</p>}<Button variant="secondary" disabled={busy} onClick={()=>setOpen(false)}>Quay lại</Button><Button loading={busy} onClick={apply}>Xác nhận kích hoạt lại</Button></CategoryDialog>}</>
}
