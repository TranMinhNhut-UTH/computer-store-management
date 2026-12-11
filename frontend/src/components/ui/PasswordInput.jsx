import { useEffect, useState } from 'react'

export function PasswordInput({ id, value, ...props }) {
  const [visible, setVisible] = useState(false)
  useEffect(() => {
    if (!value) setVisible(false)
  }, [value])

  return <div className="csm-password-control">
    <input {...props} id={id} value={value} type={visible ? 'text' : 'password'} />
    <button type="button" className="csm-password-toggle"
      disabled={props.disabled} aria-controls={id} aria-pressed={visible}
      aria-label={visible ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'} onClick={() => setVisible(show => !show)}>
      <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="1.6"
        strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
        <path d="M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6S2 12 2 12Z" />
        <circle cx="12" cy="12" r="2.5" />
        {visible && <path d="m3 3 18 18" />}
      </svg>
    </button>
  </div>
}
