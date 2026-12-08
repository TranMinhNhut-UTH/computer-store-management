import { useEffect, useState } from 'react'
import { reportsClient } from '../../api/reports.js'
import { formatQuantity } from '../../format/display.js'
export function ProductAvailability({productId,permissions,client=reportsClient}){
 const [state,setState]=useState(null)
 useEffect(()=>{setState(null);if(!permissions.includes('INVENTORY_READ'))return;const c=new AbortController();client.getProductStock(productId,{signal:c.signal}).then(x=>{if(!c.signal.aborted)setState(x)},()=>{if(!c.signal.aborted)setState({error:true})});return()=>c.abort()},[productId,permissions,client])
 if(!permissions.includes('INVENTORY_READ'))return null
 return <p>Tồn khả dụng: {state?.quantityOnHand?formatQuantity(state.quantityOnHand):state?.error?'Chưa xác minh':'Đang tải…'}. Số lượng được kiểm tra lại khi xác nhận.</p>
}
