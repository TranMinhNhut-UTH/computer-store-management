import { useTheme } from './useTheme.js'

export function ThemeToggle() {
  const { theme, toggleTheme } = useTheme()
  const dark = theme === 'dark'
  return (
    <button className="theme-toggle" type="button" role="switch" aria-label="Chế độ tối" aria-checked={dark} onClick={toggleTheme}>
      <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" aria-hidden="true">
        <circle cx="12" cy="12" r="4" /><path d="M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5" />
      </svg>
      <span className="theme-switch-track" aria-hidden="true"><span /></span>
      <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" aria-hidden="true">
        <path d="M20 14a8 8 0 0 1-10-10 8 8 0 1 0 10 10Z" />
      </svg>
    </button>
  )
}
