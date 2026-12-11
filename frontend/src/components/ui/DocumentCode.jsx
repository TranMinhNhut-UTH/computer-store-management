import { useState } from 'react'
export function DocumentCode({ value }) {
  const [expanded, setExpanded] = useState(false)
  const [copied, setCopied] = useState(false)
  return <span className="csm-document-code"><button type="button" title={value} aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>{expanded || value.length <= 22 ? value : `${value.slice(0, 9)}...${value.slice(-8)}`}</button><button type="button" aria-label={`Sao chép ${value}`} onClick={async () => { try { await navigator.clipboard.writeText(value); setCopied(true) } catch { setExpanded(true) } }}>{copied ? 'Đã sao chép' : 'Sao chép'}</button></span>
}
