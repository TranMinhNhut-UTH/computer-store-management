import { useEffect, useId, useState } from 'react'
export function SuccessNotice({ children, duration = 4000 }) {
  const id=useId();const [visible,setVisible]=useState(true)
  useEffect(()=>{const replace=e=>{if(e.detail!==id)setVisible(false)};window.addEventListener('csm:success',replace);setVisible(true);window.dispatchEvent(new window.CustomEvent('csm:success',{detail:id}));const timer=setTimeout(()=>setVisible(false),duration);return()=>{clearTimeout(timer);window.removeEventListener('csm:success',replace)}},[children,duration,id])
  return visible ? <aside className="csm-toast" role="status" aria-live="polite"><span>{children}</span><button type="button" aria-label="Đóng thông báo" onClick={()=>setVisible(false)}>×</button></aside> : null
}
