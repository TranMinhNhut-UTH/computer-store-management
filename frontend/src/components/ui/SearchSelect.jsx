import { useEffect, useId, useRef, useState } from 'react'
import { Button } from './Button.jsx'
import { RequiredMark } from './TextInput.jsx'

export function SearchSelect({
  label, value, name, selectedLabel, onChange, client, labelFor = item => item.name ?? item.fullName,
  error, disabled = false, onSelect, required = false, active = 'true',
}) {
  const id = useId()
  const trigger = useRef(null)
  const [open, setOpen] = useState(false)
  const [choice, setChoice] = useState(null)
  const [search, setSearch] = useState('')
  const [query, setQuery] = useState({ q: '', page: 0 })
  const [settled, setSettled] = useState(null)
  const current = settled?.query === query ? settled : null

  useEffect(() => {
    if (!open) return
    const timer = setTimeout(() => applySearch(search), 350)
    return () => clearTimeout(timer)
  }, [open, search])

  useEffect(() => {
    if (!open || disabled) return
    const controller = new AbortController()
    client.list({ ...query, active, size: 20 }, { signal: controller.signal }).then(result => {
      if (controller.signal.aborted) return
      if (query.page > 0 && query.page >= result.totalPages) {
        setQuery(previous => previous === query ? { ...query, page: Math.max(0, result.totalPages - 1) } : previous)
      } else setSettled({ query, result })
    }, failure => {
      if (!controller.signal.aborted) setSettled({ query, failure })
    })
    return () => controller.abort()
  }, [open, disabled, client, query, active])

  function applySearch(value) {
    const q = value.trim()
    setQuery(previous => previous.q === q ? previous : { q, page: 0 })
  }

  function close() {
    setOpen(false)
    trigger.current?.focus()
  }

  function select(item) {
    setChoice(item ? { id: item.id, label: labelFor(item) } : null)
    onChange(item?.id ?? '')
    onSelect?.(item)
    close()
  }

  const { result, failure } = current ?? {}
  return <div className="csm-selector" onKeyDown={event => {
    if (open && event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
      close()
    }
  }}>
    <label htmlFor={id}>{label}{required && <RequiredMark />}</label>
    <button ref={trigger} id={id} name={name} type="button" aria-haspopup="listbox" aria-expanded={open}
      aria-controls={open ? `${id}-choices` : undefined} aria-invalid={Boolean(error) || undefined}
      aria-describedby={error ? `${id}-error` : undefined} disabled={disabled}
      onClick={() => { setSettled(null); setOpen(!open) }}>
      {value ? selectedLabel || (choice?.id === value ? choice.label : `Đã chọn #${value}`) : `Chọn ${label.toLowerCase()}`}
    </button>
    {open && !disabled && <div className="csm-selector-panel">
      <input autoFocus aria-label={`Tìm ${label.toLowerCase()}`} role="combobox" aria-controls={`${id}-choices`}
        aria-expanded="true" value={search} onChange={event => setSearch(event.target.value)}
        onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); applySearch(search) } }} />
      {failure ? <p role="alert">{failure.status === 403 ? 'Truy cập bị từ chối.'
        : failure.status === 0 ? 'Không thể kết nối máy chủ.' : 'Không tải được lựa chọn.'}
        {![401, 403].includes(failure.status) && <Button onClick={() => setQuery(previous => ({ ...previous }))}>Thử lại</Button>}
      </p> : !result ? <p role="status">Đang tải…</p> : <>
        <div id={`${id}-choices`} role="listbox" aria-label={label}>
          <button role="option" aria-selected={!value} type="button" onClick={() => select(null)}>Bỏ chọn</button>
          {result.items.map(item => <button role="option" aria-selected={item.id === value} key={item.id}
            type="button" data-value={item.id} onClick={() => select(item)}>{labelFor(item)}</button>)}
        </div>
        {result.items.length === 0 && <p className="csm-muted">Không có kết quả.</p>}
        {result.totalPages > 0 && <div className="csm-selector-pages">
          <Button disabled={query.page === 0} onClick={() => setQuery(previous => ({ ...previous, page: previous.page - 1 }))}>Trang trước</Button>
          <span>{query.page + 1} / {result.totalPages}</span>
          <Button disabled={query.page + 1 >= result.totalPages} onClick={() => setQuery(previous => ({ ...previous, page: previous.page + 1 }))}>Trang sau</Button>
        </div>}
      </>}
    </div>}
    {error && <p id={`${id}-error`} className="csm-field-error" role="alert">{error}</p>}
  </div>
}
