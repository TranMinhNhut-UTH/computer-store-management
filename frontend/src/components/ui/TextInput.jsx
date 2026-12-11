import { useId } from 'react'
import { PasswordInput } from './PasswordInput.jsx'

export function RequiredMark() {
  return <span className="csm-required" aria-hidden="true"> *</span>
}

// Native date order is controlled by browser/OS settings, not reliably by JS locale.
export function DateFormatHint() {
  return <small className="csm-date-format"> (mm/dd/yyyy)</small>
}

export function TextInput({ label, error, hint, id, optional, ...props }) {
  const generated = useId()
  const inputId = id ?? generated
  const Input = props.type === 'password' ? PasswordInput : 'input'
  return <div className="csm-field">
    <label htmlFor={inputId}>{label}{props.required ? <RequiredMark /> : optional && <span className="csm-field-optional"> (không bắt buộc)</span>}{['date', 'datetime-local'].includes(props.type) && <DateFormatHint />}</label>
    <Input {...props} id={inputId} aria-invalid={Boolean(error) || undefined} aria-describedby={error || hint ? `${inputId}-help` : undefined} />
    {(error || hint) && <p id={`${inputId}-help`} className={error ? 'csm-field-error' : 'csm-muted'}>{error || hint}</p>}
  </div>
}
